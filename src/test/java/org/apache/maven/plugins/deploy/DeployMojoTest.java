/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.maven.plugins.deploy;

import javax.inject.Inject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.maven.api.plugin.testing.Basedir;
import org.apache.maven.api.plugin.testing.InjectMojo;
import org.apache.maven.api.plugin.testing.MojoParameter;
import org.apache.maven.api.plugin.testing.MojoTest;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.manager.ArtifactHandlerManager;
import org.apache.maven.bridge.MavenRepositorySystem;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Plugin;
import org.apache.maven.model.PluginExecution;
import org.apache.maven.model.Repository;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.MavenProjectHelper;
import org.eclipse.aether.repository.RemoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.apache.maven.api.plugin.testing.MojoExtension.setVariableValueToObject;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * @author <a href="mailto:aramirez@apache.org">Allan Ramirez</a>
 */
@MojoTest(realRepositorySession = true)
@Basedir("/unit/deploy-test")
class DeployMojoTest {

    private static final String GA_PATH = "org/apache/maven/test/maven-deploy-test/";

    @TempDir
    private Path tempDir;

    private File remoteRepo;

    private File localRepo;

    @Inject
    private MavenSession mavenSession;

    @Inject
    private MavenProject mavenProject;

    @Inject
    private MavenRepositorySystem repositorySystem;

    @Inject
    private ArtifactHandlerManager artifactHandlerManager;

    @Inject
    private MavenProjectHelper mavenProjectHelper;

    @BeforeEach
    void setUp() throws Exception {
        remoteRepo = tempDir.resolve("remote-repo").toFile();
        localRepo = tempDir.resolve("local-repo").toFile();

        Repository deploymentRepository = new Repository();
        deploymentRepository.setId("deploy-test");
        deploymentRepository.setUrl("file://" + remoteRepo.getAbsolutePath());

        mavenProject.setSnapshotArtifactRepository(
                repositorySystem.buildArtifactRepositoryFromRepo(deploymentRepository));
        mavenProject.setReleaseArtifactRepository(
                repositorySystem.buildArtifactRepositoryFromRepo(deploymentRepository));

        mavenProject.setGroupId("org.apache.maven.test");
        mavenProject.setArtifactId("maven-deploy-test");
        mavenProject.setVersion("1.0-SNAPSHOT");

        when(mavenSession.getProjects()).thenReturn(Collections.singletonList(mavenProject));
        mavenSession.getRequest().setLocalRepositoryPath(localRepo);
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployTestEnvironment(DeployMojo mojo) {
        assertNotNull(mojo);
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testBasicDeploy(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        setProjectArtifact(mavenProject, "jar");
        assertEquals("jar", mavenProject.getPackaging());

        mojo.execute();

        // check the artifact in local repository
        List<String> expectedFiles = new ArrayList<>();
        List<String> fileList = new ArrayList<>();

        expectedFiles.add("org");
        expectedFiles.add("apache");
        expectedFiles.add("maven");
        expectedFiles.add("test");
        expectedFiles.add("maven-deploy-test");
        expectedFiles.add("1.0-SNAPSHOT");
        expectedFiles.add("maven-metadata-deploy-test.xml");
        // expectedFiles.add( "maven-deploy-test-1.0-SNAPSHOT.jar" );
        // expectedFiles.add( "maven-deploy-test-1.0-SNAPSHOT.pom" );
        // as we are in SNAPSHOT the file is here twice
        expectedFiles.add("maven-metadata-deploy-test.xml");
        // extra Aether files
        expectedFiles.add("resolver-status.properties");
        expectedFiles.add("resolver-status.properties");

        File[] files = localRepo.listFiles();

        for (File file2 : Objects.requireNonNull(files)) {
            addFileToList(file2, fileList);
        }

        assertEquals(expectedFiles.size(), fileList.size());

        assertEquals(0, getSizeOfExpectedFiles(fileList, expectedFiles));

        // check the artifact in remote repository
        expectedFiles = new ArrayList<>();
        fileList = new ArrayList<>();

        expectedFiles.add("org");
        expectedFiles.add("apache");
        expectedFiles.add("maven");
        expectedFiles.add("test");
        expectedFiles.add("maven-deploy-test");
        expectedFiles.add("1.0-SNAPSHOT");
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.jar");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.jar.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.jar.sha1");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.sha1");
        // as we are in SNAPSHOT the file is here twice
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");

        files = remoteRepo.listFiles();

        for (File file1 : Objects.requireNonNull(files)) {
            addFileToList(file1, fileList);
        }

        assertEquals(expectedFiles.size(), fileList.size());

        assertEquals(0, getSizeOfExpectedFiles(fileList, expectedFiles));
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testImmediateDeployDoesNotReportAlreadyDeployed(DeployMojo mojo) throws Exception {
        configureSingleProjectReactor(mojo);
        Log log = mock(Log.class);
        mojo.setLog(log);
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        verify(log, never()).info(startsWith("Skipping already-deployed "));
    }

    @Test
    @InjectMojo(goal = "deploy")
    @MojoParameter(name = "deployAtEnd", value = "true")
    void testDeferredDeployStillDeploys(DeployMojo mojo) throws Exception {
        configureSingleProjectReactor(mojo);
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        assertTrue(new File(remoteRepo, GA_PATH + "1.0-SNAPSHOT").isDirectory());
    }

    private void configureSingleProjectReactor(DeployMojo mojo) throws IllegalAccessException {
        PluginExecution execution = new PluginExecution();
        execution.setPhase("deploy");
        execution.addGoal("deploy");
        Plugin deployPlugin = new Plugin();
        deployPlugin.setGroupId("org.apache.maven.plugins");
        deployPlugin.setArtifactId("maven-deploy-plugin");
        deployPlugin.addExecution(execution);
        mavenProject.getBuild().addPlugin(deployPlugin);
        setVariableValueToObject(mojo, "reactorProjects", Collections.singletonList(mavenProject));
        mojo.setPluginContext(new ConcurrentHashMap<>());
        when(mavenSession.getPluginContext(any(), eq(mavenProject))).thenReturn(mojo.getPluginContext());
    }

    @Test
    @InjectMojo(goal = "deploy")
    @MojoParameter(name = "skip", value = "true")
    void testSkippingDeploy(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        mojo.execute();

        File[] files = localRepo.listFiles();
        assertNull(files);

        files = remoteRepo.listFiles();
        assertNull(files);
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testBasicDeployWithPackagingAsPom(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        setProjectArtifact(mavenProject, "pom");
        mavenProject.setPackaging("pom");

        mojo.execute();

        List<String> expectedFiles = new ArrayList<>();
        List<String> fileList = new ArrayList<>();

        expectedFiles.add("org");
        expectedFiles.add("apache");
        expectedFiles.add("maven");
        expectedFiles.add("test");
        expectedFiles.add("maven-deploy-test");
        expectedFiles.add("1.0-SNAPSHOT");
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.sha1");
        // as we are in SNAPSHOT the file is here twice
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");

        File[] files = remoteRepo.listFiles();

        for (File file : Objects.requireNonNull(files)) {
            addFileToList(file, fileList);
        }

        assertEquals(expectedFiles.size(), fileList.size());

        assertEquals(0, getSizeOfExpectedFiles(fileList, expectedFiles));
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testBasicDeployWithPackagingAsBom(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        setProjectArtifact(mavenProject, "pom");
        mavenProject.setPackaging("bom");

        mojo.execute();

        List<String> expectedFiles = new ArrayList<>();
        List<String> fileList = new ArrayList<>();

        expectedFiles.add("org");
        expectedFiles.add("apache");
        expectedFiles.add("maven");
        expectedFiles.add("test");
        expectedFiles.add("maven-deploy-test");
        expectedFiles.add("1.0-SNAPSHOT");
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.sha1");
        // as we are in SNAPSHOT the file is here twice
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");

        File[] files = remoteRepo.listFiles();

        for (File file : Objects.requireNonNull(files)) {
            addFileToList(file, fileList);
        }

        assertEquals(expectedFiles.size(), fileList.size());

        assertEquals(0, getSizeOfExpectedFiles(fileList, expectedFiles));
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployIfArtifactFileIsNull(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        setProjectArtifact(mavenProject, "jar");
        mavenProject.getArtifact().setFile(null);

        try {
            mojo.execute();
            fail("Did not throw mojo execution exception");
        } catch (MojoExecutionException e) {
            // expected, message should include artifactId
            assertEquals(
                    "The packaging plugin for project maven-deploy-test did not assign a file to the build artifact",
                    e.getMessage());
        }
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployIfProjectFileIsNull(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        setProjectArtifact(mavenProject, "jar");
        mavenProject.setFile(null);

        try {
            mojo.execute();
            fail("Did not throw mojo execution exception");
        } catch (MojoExecutionException e) {
            // expected, message should include artifactId
            assertEquals("The POM for project maven-deploy-test could not be attached", e.getMessage());
        }
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployWithAttachedArtifacts(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        setProjectArtifact(mavenProject, "jar");

        mavenProjectHelper.attachArtifact(
                mavenProject,
                "jar",
                "next1",
                Files.createTempFile(tempDir, "test-artifact1", "jar").toFile());
        mavenProjectHelper.attachArtifact(
                mavenProject,
                "jar",
                "next2",
                Files.createTempFile(tempDir, "test-artifact2", "jar").toFile());

        mojo.execute();

        // check the artifacts in remote repository
        List<String> expectedFiles = new ArrayList<>();
        List<String> fileList = new ArrayList<>();

        expectedFiles.add("org");
        expectedFiles.add("apache");
        expectedFiles.add("maven");
        expectedFiles.add("test");
        expectedFiles.add("maven-deploy-test");
        expectedFiles.add("1.0-SNAPSHOT");
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.jar");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.jar.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.jar.sha1");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT.pom.sha1");

        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT-next1.jar");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT-next1.jar.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT-next1.jar.sha1");

        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT-next2.jar");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT-next2.jar.md5");
        expectedFiles.add("maven-deploy-test-1.0-SNAPSHOT-next2.jar.sha1");

        // as we are in SNAPSHOT the file is here twice
        expectedFiles.add("maven-metadata.xml");
        expectedFiles.add("maven-metadata.xml.md5");
        expectedFiles.add("maven-metadata.xml.sha1");

        File[] files = remoteRepo.listFiles();

        for (File file1 : Objects.requireNonNull(files)) {
            addFileToList(file1, fileList);
        }

        assertEquals(expectedFiles.size(), fileList.size());

        assertEquals(0, getSizeOfExpectedFiles(fileList, expectedFiles));
    }

    @Test
    @Basedir("/unit/deploy-skip-attached-artifacts")
    @InjectMojo(goal = "deploy", pom = "plugin-config.xml")
    void testSkippedAttachedArtifactsAreNotDeployed(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");
        attachArtifact("jar", "shaded");
        attachArtifact("zip", null);

        mojo.execute();

        assertDeployed(
                remoteRepo,
                GA_PATH + "1.0/maven-deploy-test-1.0.pom",
                GA_PATH + "1.0/maven-deploy-test-1.0.jar",
                GA_PATH + "1.0/maven-deploy-test-1.0.zip");
        assertFalse(new File(remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0-shaded.jar").exists());
        // the artifact stays attached to the project: only this deployment leaves it out
        assertEquals(2, mavenProject.getAttachedArtifacts().size());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testSkippedAttachedArtifactElementLeftOutMatchesAnyValue(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");
        attachArtifact("jar", "shaded");
        attachArtifact("zip", null);
        AttachedArtifact all = new AttachedArtifact();
        all.setArtifactId("maven-deploy-test");
        // a second entry selecting an artifact that an earlier entry already selected is not an error
        AttachedArtifact zip = new AttachedArtifact();
        zip.setExtension("zip");
        setVariableValueToObject(mojo, "skipAttachedArtifacts", Arrays.asList(all, zip));

        mojo.execute();

        // the main artifact has the same artifactId and the extension jar, and is deployed all the same
        assertDeployed(
                remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0.pom", GA_PATH + "1.0/maven-deploy-test-1.0.jar");
        assertFalse(new File(remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0-shaded.jar").exists());
        assertFalse(new File(remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0.zip").exists());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testSkippedAttachedArtifactMatchingNothingFailsTheBuild(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        setProjectArtifact(mavenProject, "jar");
        attachArtifact("jar", "shaded");
        AttachedArtifact misspelled = new AttachedArtifact();
        misspelled.setClassifier("shadded");
        setVariableValueToObject(mojo, "skipAttachedArtifacts", Collections.singletonList(misspelled));

        MojoExecutionException e = assertThrows(MojoExecutionException.class, mojo::execute);

        assertTrue(e.getMessage().contains("classifier=shadded"), e.getMessage());
        assertTrue(e.getMessage().contains("matches no attached artifact"), e.getMessage());
        assertFalse(remoteRepo.exists());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testEmptySkippedAttachedArtifactFailsTheBuild(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        setProjectArtifact(mavenProject, "jar");
        attachArtifact("jar", "shaded");
        setVariableValueToObject(mojo, "skipAttachedArtifacts", Collections.singletonList(new AttachedArtifact()));

        MojoExecutionException e = assertThrows(MojoExecutionException.class, mojo::execute);

        assertTrue(e.getMessage().contains("is empty"), e.getMessage());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testSkippedAttachedArtifactsNeverSelectTheConsumerPom(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");
        attachArtifact("jar", "shaded");
        // Maven 4 attaches the consumer POM to every project
        attachArtifact("pom", "consumer");
        AttachedArtifact all = new AttachedArtifact();
        all.setArtifactId("maven-deploy-test");
        setVariableValueToObject(mojo, "skipAttachedArtifacts", Collections.singletonList(all));

        mojo.execute();

        assertDeployed(
                remoteRepo,
                GA_PATH + "1.0/maven-deploy-test-1.0.pom",
                GA_PATH + "1.0/maven-deploy-test-1.0.jar",
                GA_PATH + "1.0/maven-deploy-test-1.0-consumer.pom");
        assertFalse(new File(remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0-shaded.jar").exists());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testSkippedAttachedArtifactSelectingOnlyTheConsumerPomFailsTheBuild(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        setProjectArtifact(mavenProject, "jar");
        attachArtifact("pom", "consumer");
        AttachedArtifact consumer = new AttachedArtifact();
        consumer.setClassifier("consumer");
        setVariableValueToObject(mojo, "skipAttachedArtifacts", Collections.singletonList(consumer));

        MojoExecutionException e = assertThrows(MojoExecutionException.class, mojo::execute);

        assertTrue(e.getMessage().contains("matches no attached artifact"), e.getMessage());
    }

    private void attachArtifact(String type, String classifier) throws IOException {
        mavenProjectHelper.attachArtifact(
                mavenProject,
                type,
                classifier,
                Files.createTempFile(tempDir, "test-attached", type).toFile());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testNonPomDeployWithAttachedArtifactsOnly(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());

        setProjectArtifact(mavenProject, "jar");
        mavenProjectHelper.attachArtifact(
                mavenProject,
                "jar",
                "next1",
                Files.createTempFile(tempDir, "test-artifact1", "jar").toFile());

        mavenProject.getArtifact().setFile(null);

        try {
            mojo.execute();
            fail("Did not throw mojo execution exception");
        } catch (MojoExecutionException e) {
            // expected, message should include artifactId
            assertEquals(
                    "The packaging plugin for project maven-deploy-test did not assign a main file to the project "
                            + "but it has attachments. Change packaging to 'pom'.",
                    e.getMessage());
        }
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testLegacyAltDeploymentRepositoryWithDefaultLayout(DeployMojo mojo) throws Exception {
        assertEquals(
                new RemoteRepository.Builder("altDeploymentRepository", "default", "http://localhost").build(),
                mojo.getDeploymentRepository(
                        mavenProject, null, null, "altDeploymentRepository::default::http://localhost"));
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testLegacyAltDeploymentRepositoryWithLegacyLayout(DeployMojo mojo) {
        String altDeploymentRepository = "altDeploymentRepository::legacy::http://localhost";

        try {
            mojo.getDeploymentRepository(mavenProject, null, null, altDeploymentRepository);
            fail("Should throw: Invalid legacy syntax and layout for repository.");
        } catch (MojoExecutionException e) {
            assertEquals(
                    "Invalid legacy syntax and layout for alternative repository: \"" + altDeploymentRepository
                            + "\". Use \"altDeploymentRepository::http://localhost\" instead, and only default layout is supported.",
                    e.getMessage());
        }
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testInsaneAltDeploymentRepository(DeployMojo mojo) {
        String altDeploymentRepository = "altDeploymentRepository::hey::wow::foo::http://localhost";

        try {
            mojo.getDeploymentRepository(mavenProject, null, null, altDeploymentRepository);
            fail("Should throw: Invalid legacy syntax and layout for repository.");
        } catch (MojoExecutionException e) {
            assertEquals(
                    "Invalid legacy syntax and layout for alternative repository: \"" + altDeploymentRepository
                            + "\". Use \"altDeploymentRepository::wow::foo::http://localhost\" instead, and only default layout is supported.",
                    e.getMessage());
        }
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDefaultScmSvnAltDeploymentRepository(DeployMojo mojo) throws Exception {
        assertEquals(
                new RemoteRepository.Builder("altDeploymentRepository", "default", "scm:svn:http://localhost").build(),
                mojo.getDeploymentRepository(
                        mavenProject, null, null, "altDeploymentRepository::default::scm:svn:http://localhost"));
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testLegacyScmSvnAltDeploymentRepository(DeployMojo mojo) {
        String altDeploymentRepository = "altDeploymentRepository::legacy::scm:svn:http://localhost";

        try {
            mojo.getDeploymentRepository(mavenProject, null, null, altDeploymentRepository);
            fail("Should throw: Invalid legacy syntax and layout for repository.");
        } catch (MojoExecutionException e) {
            assertEquals(
                    "Invalid legacy syntax and layout for alternative repository: \"" + altDeploymentRepository
                            + "\". Use \"altDeploymentRepository::scm:svn:http://localhost\" instead, and only default layout is supported.",
                    e.getMessage());
        }
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testAltSnapshotDeploymentRepository(DeployMojo mojo) throws Exception {
        assertEquals(
                new RemoteRepository.Builder("altSnapshotDeploymentRepository", "default", "http://localhost").build(),
                mojo.getDeploymentRepository(
                        mavenProject, "altSnapshotDeploymentRepository::http://localhost", null, null));
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testAltReleaseDeploymentRepository(DeployMojo mojo) throws Exception {
        mavenProject.setVersion("1.0");

        assertEquals(
                new RemoteRepository.Builder("altReleaseDeploymentRepository", "default", "http://localhost").build(),
                mojo.getDeploymentRepository(
                        mavenProject, null, "altReleaseDeploymentRepository::http://localhost", null));
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployRelease(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        assertDeployed(
                remoteRepo,
                GA_PATH + "maven-metadata.xml",
                GA_PATH + "1.0/maven-deploy-test-1.0.pom",
                GA_PATH + "1.0/maven-deploy-test-1.0.jar");
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployReleaseWithPackagingAsPom(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "pom");
        mavenProject.setPackaging("pom");

        mojo.execute();

        assertDeployed(remoteRepo, GA_PATH + "maven-metadata.xml", GA_PATH + "1.0/maven-deploy-test-1.0.pom");
        assertFalse(new File(remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0.jar").exists());
    }

    /**
     * {@code jar:jar} on a pom-packaged project sets the JAR as the file of {@code project.getArtifact()}; deploy must
     * still upload the POM under the {@code .pom} name (#203).
     */
    @Test
    @InjectMojo(goal = "deploy")
    void testDeployPomProjectAfterJarJarDeploysPom(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "pom");
        mavenProject.setPackaging("pom");
        Path jar = tempDir.resolve("maven-deploy-test-1.0.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.write("Manifest-Version: 1.0\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        mavenProject.getArtifact().setFile(jar.toFile());

        mojo.execute();

        Path deployedPom = remoteRepo.toPath().resolve(GA_PATH + "1.0/maven-deploy-test-1.0.pom");
        assertTrue(Files.isRegularFile(deployedPom), "missing " + deployedPom);
        assertArrayEquals(Files.readAllBytes(mavenProject.getFile().toPath()), Files.readAllBytes(deployedPom));
        assertFalse(new File(remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0.jar").exists());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployReleaseWithAttachedArtifact(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");
        mavenProjectHelper.attachArtifact(
                mavenProject,
                "jar",
                "sources",
                Files.createTempFile(tempDir, "test-sources", "jar").toFile());

        mojo.execute();

        assertDeployed(
                remoteRepo,
                GA_PATH + "maven-metadata.xml",
                GA_PATH + "1.0/maven-deploy-test-1.0.pom",
                GA_PATH + "1.0/maven-deploy-test-1.0.jar",
                GA_PATH + "1.0/maven-deploy-test-1.0-sources.jar");
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testDeployPomProjectWithAttachedClassifiedWar(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "pom");
        mavenProject.setPackaging("pom");
        // MDEPLOY-45: the war plugin attaches a classified war to a project with pom packaging
        mavenProjectHelper.attachArtifact(
                mavenProject,
                "war",
                "mdp45",
                Files.createTempFile(tempDir, "test-war", "war").toFile());

        mojo.execute();

        assertDeployed(
                remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0.pom", GA_PATH + "1.0/maven-deploy-test-1.0-mdp45.war");
    }

    @Test
    @InjectMojo(goal = "deploy")
    @MojoParameter(name = "skip", value = "releases")
    void testSkipReleasesDoesNotDeployRelease(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        assertNull(remoteRepo.listFiles());
    }

    @Test
    @InjectMojo(goal = "deploy")
    @MojoParameter(name = "skip", value = "snapshots")
    void testSkipSnapshotsDoesNotDeploySnapshot(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        assertNull(remoteRepo.listFiles());
    }

    @Test
    @InjectMojo(goal = "deploy")
    @MojoParameter(name = "skip", value = "releases")
    void testSkipReleasesDeploysSnapshot(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        String[] deployed = new File(remoteRepo, GA_PATH + "1.0-SNAPSHOT").list();
        assertNotNull(deployed);
        assertTrue(
                Arrays.asList(deployed).stream().anyMatch(name -> name.endsWith(".jar")),
                Arrays.asList(deployed).toString());
        assertTrue(
                Arrays.asList(deployed).stream().anyMatch(name -> name.endsWith(".pom")),
                Arrays.asList(deployed).toString());
    }

    @Test
    @InjectMojo(goal = "deploy")
    @MojoParameter(name = "skip", value = "snapshots")
    void testSkipSnapshotsDeploysRelease(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        assertDeployed(remoteRepo, GA_PATH + "1.0/maven-deploy-test-1.0.jar");
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testAltDeploymentRepositoryOverridesDistributionManagementForRelease(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");
        File altRepo = tempDir.resolve("alt-repo").toFile();
        setVariableValueToObject(mojo, "altDeploymentRepository", "alt-id::" + altRepo.toURI());

        mojo.execute();

        assertDeployed(
                altRepo,
                GA_PATH + "maven-metadata.xml",
                GA_PATH + "1.0/maven-deploy-test-1.0.pom",
                GA_PATH + "1.0/maven-deploy-test-1.0.jar");
        assertNull(remoteRepo.listFiles());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testAltDeploymentRepositoryOverridesDistributionManagementForSnapshot(DeployMojo mojo) throws Exception {
        mojo.setPluginContext(new ConcurrentHashMap<>());
        setProjectArtifact(mavenProject, "jar");
        File altRepo = tempDir.resolve("alt-repo").toFile();
        setVariableValueToObject(mojo, "altDeploymentRepository", "alt-id::" + altRepo.toURI());

        mojo.execute();

        assertDeployed(altRepo, GA_PATH + "maven-metadata.xml");
        String[] deployed = new File(altRepo, GA_PATH + "1.0-SNAPSHOT").list();
        assertNotNull(deployed);
        assertTrue(
                Arrays.asList(deployed).stream().anyMatch(name -> name.endsWith(".jar")),
                Arrays.asList(deployed).toString());
        assertTrue(
                Arrays.asList(deployed).stream().anyMatch(name -> name.endsWith(".pom")),
                Arrays.asList(deployed).toString());
        assertNull(remoteRepo.listFiles());
    }

    @Test
    @InjectMojo(goal = "deploy")
    @MojoParameter(name = "skip", value = "true")
    void testSkipWithoutDistributionManagement(DeployMojo mojo) throws Exception {
        // MDEPLOY-89: skipping must not look for a deployment repository
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setReleaseArtifactRepository(null);
        mavenProject.setSnapshotArtifactRepository(null);
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");

        mojo.execute();

        assertNull(remoteRepo.listFiles());
    }

    @Test
    @InjectMojo(goal = "deploy")
    void testAltDeploymentRepositoryWithoutDistributionManagement(DeployMojo mojo) throws Exception {
        // MDEPLOY-50
        mojo.setPluginContext(new ConcurrentHashMap<>());
        mavenProject.setReleaseArtifactRepository(null);
        mavenProject.setSnapshotArtifactRepository(null);
        mavenProject.setVersion("1.0");
        setProjectArtifact(mavenProject, "jar");
        File altRepo = tempDir.resolve("alt-repo").toFile();
        setVariableValueToObject(mojo, "altDeploymentRepository", "alt-id::" + altRepo.toURI());

        mojo.execute();

        assertDeployed(
                altRepo,
                GA_PATH + "maven-metadata.xml",
                GA_PATH + "1.0/maven-deploy-test-1.0.pom",
                GA_PATH + "1.0/maven-deploy-test-1.0.jar");
    }

    private void addFileToList(File file, List<String> fileList) {
        if (!file.isDirectory()) {
            fileList.add(file.getName());
        } else {
            fileList.add(file.getName());

            File[] files = file.listFiles();

            for (File file1 : Objects.requireNonNull(files)) {
                addFileToList(file1, fileList);
            }
        }
    }

    private int getSizeOfExpectedFiles(List<String> fileList, List<String> expectedFiles) {
        for (String fileName : fileList) {
            // translate uniqueVersion to -SNAPSHOT
            fileName = fileName.replaceFirst("-\\d{8}\\.\\d{6}-\\d+", "-SNAPSHOT");

            if (!expectedFiles.remove(fileName)) {
                fail(fileName + " is not included in the expected files");
            }
        }
        return expectedFiles.size();
    }

    private static void assertDeployed(File repo, String... paths) {
        for (String path : paths) {
            assertTrue(new File(repo, path).isFile(), "missing in " + repo + ": " + path);
        }
    }

    private void setProjectArtifact(MavenProject mavenProject, String type) throws IOException {
        DefaultArtifact artifact = new DefaultArtifact(
                mavenProject.getGroupId(),
                mavenProject.getArtifactId(),
                mavenProject.getVersion(),
                null,
                type,
                null,
                artifactHandlerManager.getArtifactHandler(type));
        artifact.setFile(Files.createTempFile(tempDir, "test-artifact", type).toFile());
        mavenProject.setArtifact(artifact);
    }
}
