/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.upgrade.camel418_6;

import org.apache.camel.upgrade.AbstractCamelJavaVisitor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Option;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.Validated;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;

/** Adds a review comment at calls that need an application-specific migration. */
public class FlagMethodUse extends Recipe {

    @Option(displayName = "Method pattern", description = "The method to flag where it is called.",
            example = "org.apache.camel.component.netty.NettyPayloadHelper setIn(org.apache.camel.Exchange, java.lang.Object)")
    String methodPattern;

    @Option(displayName = "Comment",
            description = "A review comment starting with the issue key used to detect an existing comment.",
            example = " CAMEL-26587: pass the NettyEndpoint to the helper.")
    String comment;

    public void setMethodPattern(String methodPattern) {
        this.methodPattern = methodPattern;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    @Override
    public String getDisplayName() {
        return "Flag a Java method call";
    }

    @Override
    public String getDescription() {
        return "Adds a review comment where Java code calls the specified method.";
    }

    @Override
    public Validated<Object> validate() {
        return super.validate().and(ReviewComment.validateComment(comment));
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new AbstractCamelJavaVisitor() {
            private final MethodMatcher method = new MethodMatcher(methodPattern);

            @Override
            protected J.MethodInvocation doVisitMethodInvocation(J.MethodInvocation invocation, ExecutionContext ctx) {
                J.MethodInvocation mi = super.doVisitMethodInvocation(invocation, ctx);
                return method.matches(mi) || matchesUntyped(mi) ? ReviewComment.java(mi, comment) : mi;
            }

            /**
             * A static call with as many arguments as the pattern, on the simple name of the imported declaring
             * type, on its fully qualified name, or statically imported.
             */
            private boolean matchesUntyped(J.MethodInvocation mi) {
                // depending on the JDK, a call that does not resolve has no type, or one without its parameters
                JavaType.Method type = mi.getMethodType();
                if (type != null && type.getParameterTypes().size() == mi.getArguments().size()) {
                    return false;
                }
                String pattern = methodPattern.trim();
                int space = pattern.indexOf(' ');
                int open = pattern.indexOf('(');
                String declaringType = pattern.substring(0, space);
                String name = pattern.substring(space + 1, open).trim();
                String args = pattern.substring(open + 1, pattern.lastIndexOf(')')).trim();
                if (args.contains("..")) {
                    return false;
                }
                long arity = args.isEmpty() ? 0 : args.split(",").length;
                long actual = mi.getArguments().stream().filter(a -> !(a instanceof J.Empty)).count();
                if (!name.equals(mi.getSimpleName()) || arity != actual) {
                    return false;
                }
                if (mi.getSelect() == null) {
                    return ReviewComment.importsStatic(getCursor(), declaringType, name);
                }
                if (mi.getSelect() instanceof J.Identifier select) {
                    return declaringType.endsWith("." + select.getSimpleName())
                           && ReviewComment.imports(getCursor(), declaringType);
                }
                return declaringType.equals(qualifiedName(mi.getSelect()));
            }

            private String qualifiedName(Expression expression) {
                if (expression instanceof J.Identifier id) {
                    return id.getSimpleName();
                }
                if (expression instanceof J.FieldAccess fa) {
                    String target = qualifiedName(fa.getTarget());
                    return target == null ? null : target + "." + fa.getSimpleName();
                }
                return null;
            }
        };
    }
}
