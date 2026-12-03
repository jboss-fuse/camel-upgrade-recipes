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
package org.apache.camel.upgrade.springboot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.maven.MavenExecutionContextView;
import org.openrewrite.maven.tree.MavenRepository;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.maven.Assertions.pomXml;
import static org.openrewrite.yaml.Assertions.yaml;

class CamelSpringBoot4186Test implements RewriteTest {
    private static final String PLATFORM = "com.redhat.camel.springboot.platform";
    private static final String CAMEL = "org.apache.camel";
    private static final String BOM = "camel-spring-boot-bom";
    private static final String OLD_BOM = "4.18.4.redhat-00008";
    private static final String OLD_CORE = "4.18.4.redhat-00007";
    private String targetBom;
    private String targetCore;

    @TempDir
    Path repository;

    @BeforeEach
    void writeArtifacts() throws IOException {
        var versions = new Properties();
        try (var stream = getClass().getResourceAsStream("/versions.properties")) {
            versions.load(stream);
        }
        targetBom = versions.getProperty("camel.springboot.version");
        targetCore = versions.getProperty("camel.target.version");
        writeBom(PLATFORM, BOM, OLD_BOM);
        writeBom(PLATFORM, BOM, targetBom);
        writeBom(CAMEL, "camel-bom", OLD_CORE);
        writeBom(CAMEL, "camel-bom", targetCore);
    }

    @Override
    public void defaults(RecipeSpec spec) {
        var ctx = new InMemoryExecutionContext();
        MavenExecutionContextView.view(ctx)
                .setAddCentralRepository(false)
                .setAddLocalRepository(false)
                .setRepositories(List.of(MavenRepository.builder().id("4.18-test")
                        .uri(repository.toUri().toString()).releases("true").snapshots("true")
                        .knownToExist(true).build()));
        spec.recipeFromResources("org.apache.camel.upgrade.CamelSpringBootMigrationRecipe")
                .executionContext(ctx).recipeExecutionContext(ctx);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "camel-spring-boot-version", "camel-spring-boot.version", "camel.springboot.version", "camel.spring.boot-version"
    })
    void upgradesPropertyManagedBomWithoutRepositoryMetadata(String property) {
        String reference = "${" + property + "}";
        rewriteRun(pomXml(pom(propertyTag(property, OLD_BOM), importedBom(PLATFORM, BOM, reference)),
                          pom(propertyTag(property, targetBom), importedBom(PLATFORM, BOM, reference))));
    }

    @Test
    void upgradesLiteralBomAndPinsCamelCoreIndependently() throws IOException {
        writeMetadata(PLATFORM, BOM, OLD_BOM, targetBom);
        writeMetadata(CAMEL, "camel-bom", OLD_CORE, targetCore);
        rewriteRun(pomXml(
                pom(propertyTag("camel.version", OLD_CORE),
                        importedBom(PLATFORM, BOM, OLD_BOM) + importedBom(CAMEL, "camel-bom", "${camel.version}")),
                pom(propertyTag("camel.version", targetCore),
                        importedBom(PLATFORM, BOM, targetBom) + importedBom(CAMEL, "camel-bom", "${camel.version}"))));
    }

    @Test
    void appliesPatchRecipeThroughTheSpringBootEntryPoint() {
        rewriteRun(pomXml(pom("", importedBom(PLATFORM, BOM, targetBom))),
                yaml(
                    """
                    - from:
                        uri: direct:start
                        steps:
                          - toD:
                              uri: "mock:out?option=#class:example.Bean"
                    """,
                    """
                    - from:
                        uri: direct:start
                        steps:
                          - toD:
                              # CAMEL-27160: since Camel 4.18.6 the options of an endpoint computed per message are bound as literal text: #class: and #property: values are not resolved, and $simple{...} in RAW() is not evaluated. Register a bean and refer to it with #bean:, or use a {{...}} property placeholder.
                              uri: "mock:out?option=#class:example.Bean"
                    """));
    }

    private void writeBom(String groupId, String artifactId, String version) throws IOException {
        Path directory = Files.createDirectories(artifactDirectory(groupId, artifactId).resolve(version));
        Files.writeString(directory.resolve(artifactId + "-" + version + ".pom"), """
                <project>
                    <modelVersion>4.0.0</modelVersion>
                    <groupId>%s</groupId>
                    <artifactId>%s</artifactId>
                    <version>%s</version>
                    <packaging>pom</packaging>
                    <dependencyManagement>
                        <dependencies>
                            <dependency>
                                <groupId>%s</groupId>
                                <artifactId>example-managed</artifactId>
                                <version>%s</version>
                            </dependency>
                        </dependencies>
                    </dependencyManagement>
                </project>
                """.formatted(groupId, artifactId, version, groupId, version));
    }

    private void writeMetadata(String groupId, String artifactId, String oldVersion, String targetVersion) throws IOException {
        Files.writeString(artifactDirectory(groupId, artifactId).resolve("maven-metadata.xml"), """
                <metadata>
                    <groupId>%s</groupId>
                    <artifactId>%s</artifactId>
                    <versioning>
                        <versions><version>%s</version><version>%s</version></versions>
                    </versioning>
                </metadata>
                """.formatted(groupId, artifactId, oldVersion, targetVersion));
    }

    private Path artifactDirectory(String groupId, String artifactId) {
        return repository.resolve(groupId.replace('.', '/')).resolve(artifactId);
    }

    private static String propertyTag(String key, String value) {
        return """
                <%1$s>%2$s</%1$s>
                """.formatted(key, value).indent(8);
    }

    private static String importedBom(String groupId, String artifactId, String version) {
        return """
                <dependency>
                    <groupId>%s</groupId>
                    <artifactId>%s</artifactId>
                    <version>%s</version>
                    <type>pom</type>
                    <scope>import</scope>
                </dependency>
                """.formatted(groupId, artifactId, version).indent(12);
    }

    private static String pom(String properties, String imports) {
        return """
               <project>
                   <modelVersion>4.0.0</modelVersion>
                   <groupId>com.example</groupId>
                   <artifactId>example</artifactId>
                   <version>1.0</version>
                   <properties>
               %s        <maven.compiler.release>17</maven.compiler.release>
                   </properties>
                   <dependencyManagement>
                       <dependencies>
               %s        </dependencies>
                   </dependencyManagement>
               </project>
               """.formatted(properties, imports);
    }
}
