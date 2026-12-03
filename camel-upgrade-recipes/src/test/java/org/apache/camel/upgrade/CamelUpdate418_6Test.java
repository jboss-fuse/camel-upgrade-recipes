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

public class CamelUpdate418_6Test implements RewriteTest {
    private static final String JAXB_COMMENT = " CAMEL-27052: since Camel 4.18.6 the JAXB data format ignores this header unless its allowPartClassFromHeader option is true (xml.in/xml.out.allowPartClassFromHeader with REST binding); otherwise its partClass and partNamespace apply.";
    private static final String NETTY_COMMENT = " CAMEL-26587: since Camel 4.18.6 this method no longer unmarshals a DefaultExchangeHolder: call the overload that takes the NettyEndpoint, whose transferExchange option decides.";
    private static final String DYNAMIC_COMMENT = " CAMEL-27160: since Camel 4.18.6 the options of an endpoint computed per message are bound as literal text: #class: and #property: values are not resolved, and $simple{...} in RAW() is not evaluated. Register a bean and refer to it with #bean:, or use a {{...}} property placeholder.";

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResource("/META-INF/rewrite/4.18.6.yaml", "org.apache.camel.upgrade.camel418_6.CamelMigrationRecipe")
            .parser(CamelTestUtil.parserFromClasspath(CamelTestUtil.CamelVersion.v4_18_1, "camel-api", "camel-core-model", "camel-support"))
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
    void flagJaxbPartClassHeadersJava() {
        rewriteRun(
                mavenProject("test-jaxb",
                        fixture("camel-jaxb"),
                        //language=java
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;
                                import org.apache.camel.converter.jaxb.JaxbConstants;

                                public class JaxbRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("direct:marshal")
                                            .setHeader("CamelJaxbPartClass", constant("com.example.Order"))
                                            .setHeader(JaxbConstants.JAXB_PART_NAMESPACE, constant("{urn:orders}order"))
                                            .log("part class ${header.CamelJaxbPartClass}")
                                            .marshal().jaxb("com.example");
                                    }
                                }
                                """,
                                """
                                import org.apache.camel.builder.RouteBuilder;
                                import org.apache.camel.converter.jaxb.JaxbConstants;

                                public class JaxbRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("direct:marshal")
                                            .setHeader(/*%1$s*/"CamelJaxbPartClass", constant("com.example.Order"))
                                            .setHeader(/*%1$s*/JaxbConstants.JAXB_PART_NAMESPACE, constant("{urn:orders}order"))
                                            .log("part class ${header.CamelJaxbPartClass}")
                                            .marshal().jaxb("com.example");
                                    }
                                }
                                """.formatted(JAXB_COMMENT)
                        )
                )
        );
    }

    @Test
    void flagJaxbPartClassHeadersXmlAndYaml() {
        rewriteRun(
                mavenProject("test-jaxb-dsl",
                        fixture("camel-jaxb"),
                        //language=xml
                        xml(
                                """
                                <route xmlns="http://camel.apache.org/schema/spring">
                                    <from uri="direct:marshal"/>
                                    <setHeader name="CamelJaxbPartClass">
                                        <constant>com.example.Order</constant>
                                    </setHeader>
                                    <to uri="mock:out"/>
                                </route>
                                """,
                                """
                                <route xmlns="http://camel.apache.org/schema/spring">
                                    <from uri="direct:marshal"/>
                                    <!--%1$s-->
                                    <setHeader name="CamelJaxbPartClass">
                                        <constant>com.example.Order</constant>
                                    </setHeader>
                                    <to uri="mock:out"/>
                                </route>
                                """.formatted(JAXB_COMMENT)
                        ),
                        //language=yaml
                        yaml(
                                """
                                - route:
                                    from:
                                      uri: "direct:marshal"
                                      steps:
                                        - setHeader:
                                            constant: "com.example.Order"
                                            name: CamelJaxbPartClass
                                        - to:
                                            uri: "mock:out"
                                """,
                                """
                                - route:
                                    from:
                                      uri: "direct:marshal"
                                      steps:
                                        - setHeader:
                                            constant: "com.example.Order"
                                            #%1$s
                                            name: CamelJaxbPartClass
                                        - to:
                                            uri: "mock:out"
                                """.formatted(JAXB_COMMENT)
                        )
                )
        );
    }

    @Test
    void flagNettyPayloadHelperWithoutEndpoint() {
        rewriteRun(
                mavenProject("test-netty",
                        fixture("camel-netty"),
                        //language=java
                        java(
                                """
                                import org.apache.camel.Exchange;
                                import org.apache.camel.component.netty.NettyEndpoint;
                                import org.apache.camel.component.netty.NettyPayloadHelper;

                                import static org.apache.camel.component.netty.NettyPayloadHelper.setOut;

                                public class PayloadCodec {
                                    void read(Exchange exchange, Object payload) {
                                        NettyPayloadHelper.setIn(exchange, payload);
                                    }

                                    void write(Exchange exchange, Object payload) {
                                        setOut(exchange, payload);
                                    }

                                    void reply(NettyEndpoint endpoint, Exchange exchange, Object payload) {
                                        NettyPayloadHelper.setOut(endpoint, exchange, payload);
                                    }
                                }
                                """,
                                """
                                import org.apache.camel.Exchange;
                                import org.apache.camel.component.netty.NettyEndpoint;
                                import org.apache.camel.component.netty.NettyPayloadHelper;

                                import static org.apache.camel.component.netty.NettyPayloadHelper.setOut;

                                public class PayloadCodec {
                                    void read(Exchange exchange, Object payload) {
                                        /*%1$s*/NettyPayloadHelper.setIn(exchange, payload);
                                    }

                                    void write(Exchange exchange, Object payload) {
                                        /*%1$s*/setOut(exchange, payload);
                                    }

                                    void reply(NettyEndpoint endpoint, Exchange exchange, Object payload) {
                                        NettyPayloadHelper.setOut(endpoint, exchange, payload);
                                    }
                                }
                                """.formatted(NETTY_COMMENT)
                        )
                )
        );
    }

    @Test
    void flagDynamicEndpointOptionValuesJava() {
        rewriteRun(
                mavenProject("test-dynamic",
                        fixture("camel-core"),
                        //language=java
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class DynamicRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("direct:audit")
                                            .to("log:static?exchangeFormatter=#class:com.foo.MyFormatter")
                                            .toD("log:audit?exchangeFormatter=#class:com.foo.MyFormatter&marker=${header.customer}")
                                            .toD("log:audit?exchangeFormatter=#bean:myFormatter&marker=${header.customer}")
                                            .toD("log:out", "log:a?exchangeFormatter=#class:com.foo.NotAUri", "result")
                                            .enrich(simple("ftp:joe@${header.host}?password=RAW(pre-$simple{env:FTP_PASSWORD})"))
                                            .enrich("direct:lookup", (original, resource) -> {
                                                original.getIn().setHeader("next", "log:x?exchangeFormatter=#class:com.foo.Other");
                                                return original;
                                            })
                                            .recipientList(simple("sql:${header.query}?dataSource=#property:ds"));
                                        Audit.toD("log:audit?exchangeFormatter=#class:com.foo.MyFormatter");
                                    }

                                    static class Audit {
                                        static void toD(String uri) {
                                        }
                                    }
                                }
                                """,
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class DynamicRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("direct:audit")
                                            .to("log:static?exchangeFormatter=#class:com.foo.MyFormatter")
                                            .toD(/*%1$s*/"log:audit?exchangeFormatter=#class:com.foo.MyFormatter&marker=${header.customer}")
                                            .toD("log:audit?exchangeFormatter=#bean:myFormatter&marker=${header.customer}")
                                            .toD("log:out", "log:a?exchangeFormatter=#class:com.foo.NotAUri", "result")
                                            .enrich(simple(/*%1$s*/"ftp:joe@${header.host}?password=RAW(pre-$simple{env:FTP_PASSWORD})"))
                                            .enrich("direct:lookup", (original, resource) -> {
                                                original.getIn().setHeader("next", "log:x?exchangeFormatter=#class:com.foo.Other");
                                                return original;
                                            })
                                            .recipientList(simple(/*%1$s*/"sql:${header.query}?dataSource=#property:ds"));
                                        Audit.toD("log:audit?exchangeFormatter=#class:com.foo.MyFormatter");
                                    }

                                    static class Audit {
                                        static void toD(String uri) {
                                        }
                                    }
                                }
                                """.formatted(DYNAMIC_COMMENT)
                        )
                )
        );
    }

    @Test
    void flagDynamicEndpointOptionValuesXmlAndYaml() {
        rewriteRun(
                mavenProject("test-dynamic-dsl",
                        fixture("camel-core"),
                        //language=xml
                        xml(
                                """
                                <route xmlns="http://camel.apache.org/schema/spring">
                                    <from uri="direct:audit"/>
                                    <toD uri="log:audit?exchangeFormatter=#class:com.foo.MyFormatter&amp;marker=${header.customer}"/>
                                    <to uri="log:static?exchangeFormatter=#class:com.foo.MyFormatter"/>
                                </route>
                                """,
                                """
                                <route xmlns="http://camel.apache.org/schema/spring">
                                    <from uri="direct:audit"/>
                                    <!--%1$s-->
                                    <toD uri="log:audit?exchangeFormatter=#class:com.foo.MyFormatter&amp;marker=${header.customer}"/>
                                    <to uri="log:static?exchangeFormatter=#class:com.foo.MyFormatter"/>
                                </route>
                                """.formatted(DYNAMIC_COMMENT)
                        ),
                        //language=yaml
                        yaml(
                                """
                                - route:
                                    from:
                                      uri: "direct:audit"
                                      steps:
                                        - toD:
                                            id: audit
                                            uri: "log:audit?exchangeFormatter=#class:com.foo.MyFormatter&marker=${header.customer}"
                                """,
                                """
                                - route:
                                    from:
                                      uri: "direct:audit"
                                      steps:
                                        - toD:
                                            id: audit
                                            #%1$s
                                            uri: "log:audit?exchangeFormatter=#class:com.foo.MyFormatter&marker=${header.customer}"
                                """.formatted(DYNAMIC_COMMENT)
                        )
                )
        );
    }

    @Test
    void flagsAreNotDuplicatedWhenEdited() {
        // a comment with the same JIRA key, even edited by the user, is not added again
        rewriteRun(
                spec -> spec.expectedCyclesThatMakeChanges(0),
                mavenProject("test-reviewed",
                        fixture("camel-core"),
                        //language=java
                        java(
                                """
                                import org.apache.camel.builder.RouteBuilder;

                                public class ReviewedRoute extends RouteBuilder {
                                    @Override
                                    public void configure() {
                                        from("direct:audit")
                                            .toD(/* CAMEL-27160: reviewed, MyFormatter is registered */"log:audit?exchangeFormatter=#class:com.foo.MyFormatter");
                                    }
                                }
                                """
                        ),
                        //language=xml
                        xml(
                                """
                                <route xmlns="http://camel.apache.org/schema/spring">
                                    <from uri="direct:audit"/>
                                    <!-- CAMEL-27160: reviewed -->
                                    <!-- the formatter is registered -->
                                    <toD uri="log:audit?exchangeFormatter=#class:com.foo.MyFormatter"/>
                                </route>
                                """
                        )
                )
        );
    }
}
