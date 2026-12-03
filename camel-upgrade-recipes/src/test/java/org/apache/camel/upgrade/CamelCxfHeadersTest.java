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
package org.apache.camel.upgrade;

import org.junit.jupiter.api.Test;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpecs;
import org.openrewrite.test.TypeValidation;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.maven.Assertions.pomXml;
import static org.openrewrite.xml.Assertions.xml;
import static org.openrewrite.yaml.Assertions.yaml;

class CamelCxfHeadersTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResource("/META-INF/rewrite/4.18.3.yaml", "org.apache.camel.upgrade.camel418_3.CamelMigrationRecipe")
                .parser(CamelTestUtil.parserFromClasspath(CamelTestUtil.CamelVersion.v4_18_1, "camel-api",
                        "camel-core-model", "camel-support"))
                .typeValidationOptions(TypeValidation.none());
    }

    private SourceSpecs fixture(String artifactId) {
        return pomXml("""
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>com.example</groupId>
                    <artifactId>example</artifactId>
                    <version>1.0</version>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.camel</groupId>
                            <artifactId>%s</artifactId>
                            <version>4.18.1</version>
                        </dependency>
                    </dependencies>
                </project>
                """.formatted(artifactId));
    }
    @Test
    void cxfHeadersMigrationJava() {
        //language=java
        rewriteRun(
                mavenProject("test-cxf",
                        fixture("camel-cxf-rest"),
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class CxfRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("cxf:bean:orderService")
                                            .choice()
                                                .when(header("operationName").isEqualTo("placeOrder")).to("direct:place")
                                            .end()
                                            .log("operation ${header.operationName} in ${header.operationNamespace}");

                                        from("direct:call")
                                            .setHeader("operationName", constant("getOrder"))
                                            .setHeader("operationNamespace", constant("http://example.com/orders"))
                                            .to("cxf:bean:orderClient");
                                    }
                                }
                                """,
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class CxfRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("cxf:bean:orderService")
                                            .choice()
                                                .when(header("CamelCxfOperationName").isEqualTo("placeOrder")).to("direct:place")
                                            .end()
                                            .log("operation ${header.CamelCxfOperationName} in ${header.CamelCxfOperationNamespace}");

                                        from("direct:call")
                                            .setHeader("CamelCxfOperationName", constant("getOrder"))
                                            .setHeader("CamelCxfOperationNamespace", constant("http://example.com/orders"))
                                            .to("cxf:bean:orderClient");
                                    }
                                }
                                """
                        )
                )
        );
    }

    @Test
    void cxfHeadersMigrationXmlAndYaml() {
        rewriteRun(
                mavenProject("test-cxf-dsl",
                        fixture("camel-cxf-rest"),
                        //language=xml
                        xml(
                                """
                                <routes xmlns="http://camel.apache.org/schema/spring">
                                    <route>
                                        <from uri="direct:call"/>
                                        <setHeader name="operationName">
                                            <constant>getCustomer</constant>
                                        </setHeader>
                                        <to uri="cxfrs:bean:customerClient"/>
                                    </route>
                                </routes>
                                """,
                                """
                                <routes xmlns="http://camel.apache.org/schema/spring">
                                    <route>
                                        <from uri="direct:call"/>
                                        <setHeader name="CamelCxfOperationName">
                                            <constant>getCustomer</constant>
                                        </setHeader>
                                        <to uri="cxfrs:bean:customerClient"/>
                                    </route>
                                </routes>
                                """
                        ),
                        //language=yaml
                        yaml(
                                """
                                - route:
                                    from:
                                      uri: "cxfrs:bean:customerService"
                                      steps:
                                        - toD:
                                            uri: "direct:${header.operationName}"
                                """,
                                """
                                - route:
                                    from:
                                      uri: "cxfrs:bean:customerService"
                                      steps:
                                        - toD:
                                            uri: "direct:${header.CamelCxfOperationName}"
                                """
                        )
                )
        );
    }

    @Test
    void cxfHeadersMigrationEndpointDsl() {
        //language=java
        rewriteRun(
                // camel-endpointdsl 4.0.3 still has the former header name builder methods
                spec -> spec.parser(CamelTestUtil.parserFromClasspath(CamelTestUtil.CamelVersion.v4_18_1, "camel-api",
                        "camel-core-model", "camel-support", "camel-endpointdsl")),
                mavenProject("test-cxf-endpoint-dsl",
                        fixture("camel-cxf-rest"),
                        java(
                                """
                                import org.apache.camel.builder.endpoint.EndpointRouteBuilder;

                                public class CxfDslRoute extends EndpointRouteBuilder {
                                    @Override
                                    public void configure() {
                                        from(direct("call"))
                                            .setHeader(cxf().operationName(), constant("getOrder"))
                                            .setHeader(cxf().operationNamespace(), constant("http://example.com/orders"))
                                            .setHeader(cxfrs().operationName(), constant("getCustomer"))
                                            .to(cxf("bean:orderClient"));
                                    }
                                }
                                """,
                                """
                                import org.apache.camel.builder.endpoint.EndpointRouteBuilder;

                                public class CxfDslRoute extends EndpointRouteBuilder {
                                    @Override
                                    public void configure() {
                                        from(direct("call"))
                                            .setHeader(cxf().cxfOperationName(), constant("getOrder"))
                                            .setHeader(cxf().cxfOperationNamespace(), constant("http://example.com/orders"))
                                            .setHeader(cxfrs().cxfOperationName(), constant("getCustomer"))
                                            .to(cxf("bean:orderClient"));
                                    }
                                }
                                """
                        )
                )
        );
    }

    @Test
    void cxfHeadersLeaveMigratedFilesAlone() {
        // a file written for the new names may read an application header named operationName on purpose
        //language=java
        rewriteRun(
                spec -> spec.expectedCyclesThatMakeChanges(0),
                mavenProject("test-cxf-migrated",
                        fixture("camel-cxf-rest"),
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class JmsToCxfRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("jms:queue:orders")
                                            .setHeader("CamelCxfOperationName", header("operationName"))
                                            .to("cxf:bean:orderClient");
                                    }
                                }
                                """
                        ),
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;
                                import org.apache.camel.component.cxf.common.message.CxfConstants;

                                public class JmsToCxfConstantRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("jms:queue:invoices")
                                            .setHeader(CxfConstants.OPERATION_NAME, header("operationName"))
                                            .to("cxf:bean:invoiceClient");
                                    }
                                }
                                """
                        ),
                        java(
                                """
                                import org.apache.camel.builder.endpoint.EndpointRouteBuilder;

                                public class JmsToCxfDslRoute extends EndpointRouteBuilder {
                                    @Override
                                    public void configure() {
                                        from(jms("queue:payments"))
                                            .setHeader(cxf().cxfOperationName(), header("operationName"))
                                            .to(cxf("bean:paymentClient"));
                                    }
                                }
                                """
                        )
                )
        );
    }

    @Test
    void cxfHeadersLeaveRoutesWithoutCxfAlone() {
        // a module with camel-cxf may have other routes that use an application header named operationName
        //language=java
        rewriteRun(
                spec -> spec.expectedCyclesThatMakeChanges(0),
                mavenProject("test-cxf-other-routes",
                        fixture("camel-cxf-rest"),
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class DispatchRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("jms:queue:commands")
                                            .toD("direct:${header.operationName}");
                                    }
                                }
                                """
                        )
                )
        );
    }

    @Test
    void preconditionBlocksCxfHeadersWithoutDependency() {
        //language=java
        rewriteRun(
                spec -> spec.expectedCyclesThatMakeChanges(0),
                mavenProject("test-no-cxf",
                        fixture("camel-http"),
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class HttpRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("direct:call")
                                            .setHeader("operationName", constant("getOrder"))
                                            .to("http://example.com/orders");
                                    }
                                }
                                """
                        )
                )
        );
    }
}
