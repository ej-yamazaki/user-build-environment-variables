package io.jenkins.plugins.userbuildenv;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import hudson.EnvVars;
import hudson.Functions;
import hudson.model.Cause;
import hudson.model.CauseAction;
import hudson.model.FreeStyleBuild;
import hudson.model.FreeStyleProject;
import hudson.model.ParametersAction;
import hudson.model.ParametersDefinitionProperty;
import hudson.model.Result;
import hudson.model.StringParameterDefinition;
import hudson.model.StringParameterValue;
import hudson.model.TaskListener;
import hudson.model.User;
import hudson.model.userproperty.UserPropertyCategory;
import hudson.model.queue.QueueTaskFuture;
import hudson.tasks.BuildTrigger;
import hudson.tasks.BatchFile;
import hudson.tasks.Shell;
import hudson.triggers.TimerTrigger;
import java.util.List;
import java.util.Map;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;
import org.jenkinsci.plugins.workflow.job.WorkflowRun;
import org.junit.Rule;
import org.junit.Test;
import org.jvnet.hudson.test.JenkinsRule;

public class UserBuildEnvironmentVariablesTest {
    @Rule
    public JenkinsRule jenkins = new JenkinsRule();

    @Test
    public void parsesAllSupportedSyntax() {
        UserBuildEnvironmentVariables property = new UserBuildEnvironmentVariables(
                "# comment\n\nELY_RZLIC_PRODUCT_VERSION=12\nEMPTY=\nVALUE_WITH_EQUALS=left=right\n");

        assertEquals(
                Map.of(
                        "ELY_RZLIC_PRODUCT_VERSION",
                        "12",
                        "EMPTY",
                        "",
                        "VALUE_WITH_EQUALS",
                        "left=right"),
                property.getParsedVariables());
    }

    @Test
    public void rejectsMalformedAndDuplicateNames() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new UserBuildEnvironmentVariables("NOT_AN_ASSIGNMENT"));
        assertThrows(IllegalArgumentException.class, () -> new UserBuildEnvironmentVariables("9NAME=value"));
        assertThrows(IllegalArgumentException.class, () -> new UserBuildEnvironmentVariables("BAD-NAME=value"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new UserBuildEnvironmentVariables("DUPLICATE=one\nDUPLICATE=two"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new UserBuildEnvironmentVariables("CaseName=one\nCASENAME=two"));
    }

    @Test
    public void persistsVariablesAfterReload() throws Exception {
        User user = User.getById("alice", true);
        user.addProperty(new UserBuildEnvironmentVariables(
                "ELY_RZLIC_PRODUCT_VERSION=12\nEMPTY=\nVALUE_WITH_EQUALS=a=b"));

        user.reload();
        UserBuildEnvironmentVariables reloaded = user.getProperty(UserBuildEnvironmentVariables.class);

        assertEquals(
                Map.of(
                        "ELY_RZLIC_PRODUCT_VERSION",
                        "12",
                        "EMPTY",
                        "",
                        "VALUE_WITH_EQUALS",
                        "a=b"),
                reloaded.getParsedVariables());
        assertEquals(
                UserPropertyCategory.Preferences.class,
                reloaded.getDescriptor().getUserPropertyCategory().getClass());
    }

    @Test
    public void injectsVariablesIntoFreestyleProcessAndKeepsJobParameters() throws Exception {
        configureUser("alice", "USER_BUILD_TOKEN=user-value\nJOB_TOKEN=user-should-not-win");
        FreeStyleProject project = jenkins.createFreeStyleProject("freestyle");
        project.addProperty(new ParametersDefinitionProperty(
                new StringParameterDefinition("JOB_TOKEN", "job-value")));
        project.getBuildersList().add(echo("USER_BUILD_TOKEN", "JOB_TOKEN"));

        FreeStyleBuild build = startForUser(project, "alice",
                new ParametersAction(new StringParameterValue("JOB_TOKEN", "job-value")));

        jenkins.assertBuildStatusSuccess(build);
        assertLogContains(build, "USER_BUILD_TOKEN=user-value");
        assertLogContains(build, "JOB_TOKEN=job-value");
        assertLogContains(build, "[UserBuildEnvironment] Applied:");
        assertLogContains(build, "[UserBuildEnvironment]   USER_BUILD_TOKEN");
        assertLogContains(build, "[UserBuildEnvironment] Overridden by build parameters:");
        assertLogContains(build, "[UserBuildEnvironment]   JOB_TOKEN");
    }

    @Test
    public void logsUserAndAppliedNamesWithoutValues() throws Exception {
        configureUser(
                "logging-user",
                "MY_CUSTOM_VARIABLE=sensitive-configured-value\nENV_VARIABLE=\n");
        FreeStyleProject project = jenkins.createFreeStyleProject("console-report");
        project.getBuildersList().add(echo("console_marker"));

        FreeStyleBuild build = startForUser(project, "logging-user");
        String log = String.join("\n", build.getLog(1000));

        assertTrue(log.contains("[UserBuildEnvironment] User: logging-user"));
        assertTrue(log.contains("[UserBuildEnvironment] Applied:"));
        assertTrue(log.contains("[UserBuildEnvironment]   MY_CUSTOM_VARIABLE"));
        assertTrue(log.contains("[UserBuildEnvironment]   ENV_VARIABLE (empty)"));
        assertFalse(log.contains("sensitive-configured-value"));
    }

    @Test
    public void injectsVariablesIntoPipeline() throws Exception {
        configureUser("pipeline-user", "USER_BUILD_TOKEN=pipeline-value");
        WorkflowJob project = jenkins.createProject(WorkflowJob.class, "pipeline");
        project.setDefinition(new CpsFlowDefinition(
                "echo \"USER_BUILD_TOKEN=${env.USER_BUILD_TOKEN}\"", true));

        QueueTaskFuture<WorkflowRun> future = project.scheduleBuild2(
                0, new CauseAction(new Cause.UserIdCause("pipeline-user")));
        WorkflowRun build = jenkins.assertBuildStatusSuccess(future);

        jenkins.assertLogContains("USER_BUILD_TOKEN=pipeline-value", build);
    }

    @Test
    public void injectsVariablesIntoDeclarativePipeline() throws Exception {
        configureUser("declarative-user", "USER_BUILD_TOKEN=declarative-value");
        WorkflowJob project = jenkins.createProject(WorkflowJob.class, "declarative-pipeline");
        project.setDefinition(new CpsFlowDefinition(
                """
                pipeline {
                  agent none
                  stages {
                    stage('verify') {
                      steps {
                        echo "USER_BUILD_TOKEN=${env.USER_BUILD_TOKEN}"
                      }
                    }
                  }
                }
                """,
                true));

        QueueTaskFuture<WorkflowRun> future = project.scheduleBuild2(
                0, new CauseAction(new Cause.UserIdCause("declarative-user")));
        WorkflowRun build = jenkins.assertBuildStatusSuccess(future);

        jenkins.assertLogContains("USER_BUILD_TOKEN=declarative-value", build);
    }

    @Test
    public void isolatesDifferentUsersAndUnconfiguredUsers() throws Exception {
        configureUser("alice", "USER_BUILD_TOKEN=alice");
        configureUser("bob", "USER_BUILD_TOKEN=bob");
        FreeStyleProject project = jenkins.createFreeStyleProject("users");
        project.getBuildersList().add(echo("USER_BUILD_TOKEN"));

        FreeStyleBuild alice = startForUser(project, "alice");
        FreeStyleBuild bob = startForUser(project, "bob");
        FreeStyleBuild charlie = startForUser(project, "charlie");

        assertLogContains(alice, "USER_BUILD_TOKEN=alice");
        assertLogContains(bob, "USER_BUILD_TOKEN=bob");
        assertLogContains(charlie, "USER_BUILD_TOKEN=");
    }

    @Test
    public void automatedBuildsDoNotUseUserVariables() throws Exception {
        configureUser("alice", "USER_BUILD_TOKEN=must-not-appear");
        FreeStyleProject project = jenkins.createFreeStyleProject("automated");
        project.getBuildersList().add(echo("USER_BUILD_TOKEN"));

        QueueTaskFuture<FreeStyleBuild> future = project.scheduleBuild2(
                0, new CauseAction(new TimerTrigger.TimerTriggerCause()));
        FreeStyleBuild build = jenkins.assertBuildStatusSuccess(future);

        assertLogContains(build, "USER_BUILD_TOKEN=");
        assertFalse(build.getLog().contains("must-not-appear"));
        assertFalse(build.getLog().contains("[UserBuildEnvironment]"));
    }

    @Test
    public void resolvesDirectInitiatingUser() {
        assertEquals(
                "alice",
                UserBuildEnvironmentContributor.findInitiatingUserId(
                        List.of(new Cause.UserIdCause("alice"))));
    }

    @Test
    public void resolvesNestedUpstreamInitiatingUser() throws Exception {
        FreeStyleBuild parent = buildWithCause(
                "nested-parent", new Cause.UserIdCause("alice"));
        FreeStyleBuild child = buildWithCause(
                "nested-child", new Cause.UpstreamCause(parent));
        Cause.UpstreamCause grandchildCause = new Cause.UpstreamCause(child);

        assertEquals(
                "alice",
                UserBuildEnvironmentContributor.findInitiatingUserId(List.of(grandchildCause)));
    }

    @Test
    public void acceptsMultipleReferencesToTheSameUser() throws Exception {
        FreeStyleBuild parent = buildWithCause(
                "duplicate-user-parent", new Cause.UserIdCause("alice"));

        assertEquals(
                "alice",
                UserBuildEnvironmentContributor.findInitiatingUserId(List.of(
                        new Cause.UserIdCause("alice"), new Cause.UpstreamCause(parent))));
    }

    @Test
    public void rejectsConflictingInitiatingUsers() throws Exception {
        FreeStyleBuild parent = buildWithCause(
                "conflicting-user-parent", new Cause.UserIdCause("bob"));

        assertNull(UserBuildEnvironmentContributor.findInitiatingUserId(List.of(
                new Cause.UserIdCause("alice"), new Cause.UpstreamCause(parent))));
    }

    @Test
    public void ignoresMissingOrIncompleteUpstreamCauses() throws Exception {
        FreeStyleBuild automatedParent = buildWithCause(
                "incomplete-parent", new TimerTrigger.TimerTriggerCause());
        Cause.UpstreamCause upstreamCause = new Cause.UpstreamCause(automatedParent);
        upstreamCause.getUpstreamCauses().add(null);

        assertNull(UserBuildEnvironmentContributor.findInitiatingUserId(List.of(upstreamCause)));
        assertNull(UserBuildEnvironmentContributor.findInitiatingUserId(List.of(new MissingCauses(automatedParent))));
    }

    @Test
    public void downstreamFreestyleBuildReceivesOriginalUserVariables() throws Exception {
        configureUser("alice", "DOWNSTREAM_TOKEN=from-alice\nDOWNSTREAM_PARAMETER=user-value");
        FreeStyleProject downstream = jenkins.createFreeStyleProject("downstream");
        downstream.addProperty(new ParametersDefinitionProperty(
                new StringParameterDefinition("DOWNSTREAM_PARAMETER", "parameter-value")));
        downstream.getBuildersList().add(echo("DOWNSTREAM_TOKEN", "DOWNSTREAM_PARAMETER"));
        FreeStyleProject upstream = jenkins.createFreeStyleProject("upstream");
        upstream.getPublishersList().add(new BuildTrigger(downstream.getFullName(), Result.SUCCESS));

        jenkins.assertBuildStatusSuccess(startForUser(upstream, "alice"));
        jenkins.waitUntilNoActivity();
        FreeStyleBuild downstreamBuild = downstream.getLastBuild();

        jenkins.assertBuildStatusSuccess(downstreamBuild);
        assertLogContains(downstreamBuild, "DOWNSTREAM_TOKEN=from-alice");
        assertLogContains(downstreamBuild, "[UserBuildEnvironment] User: alice");
        assertLogContains(downstreamBuild, "[UserBuildEnvironment] Applied:");
        assertLogContains(downstreamBuild, "[UserBuildEnvironment]   DOWNSTREAM_TOKEN");
        assertLogContains(downstreamBuild, "[UserBuildEnvironment] Overridden by build parameters:");
        assertLogContains(downstreamBuild, "[UserBuildEnvironment]   DOWNSTREAM_PARAMETER");
        assertLogContains(downstreamBuild, "DOWNSTREAM_PARAMETER=parameter-value");
        assertFalse(downstreamBuild.getLog().contains("DOWNSTREAM_PARAMETER=user-value"));
    }

    @Test
    public void concurrentBuildsKeepTheirUserSnapshotsIsolated() throws Exception {
        jenkins.jenkins.setNumExecutors(2);
        configureUser("alice", "USER_BUILD_TOKEN=alice");
        configureUser("bob", "USER_BUILD_TOKEN=bob");
        FreeStyleProject project = jenkins.createFreeStyleProject("concurrent");
        project.setConcurrentBuild(true);
        project.getBuildersList().add(pauseBriefly());
        project.getBuildersList().add(echo("USER_BUILD_TOKEN"));

        QueueTaskFuture<FreeStyleBuild> aliceFuture = project.scheduleBuild2(
                0, new CauseAction(new Cause.UserIdCause("alice")));
        aliceFuture.getStartCondition().get();
        QueueTaskFuture<FreeStyleBuild> bobFuture = project.scheduleBuild2(
                0, new CauseAction(new Cause.UserIdCause("bob")));
        FreeStyleBuild alice = jenkins.assertBuildStatusSuccess(aliceFuture);
        FreeStyleBuild bob = jenkins.assertBuildStatusSuccess(bobFuture);

        assertLogContains(alice, "USER_BUILD_TOKEN=alice");
        assertLogContains(bob, "USER_BUILD_TOKEN=bob");
    }

    @Test
    public void changingUserSettingsDoesNotChangeAStartedBuildSnapshot() throws Exception {
        configureUser("alice", "USER_BUILD_TOKEN=before");
        FreeStyleProject project = jenkins.createFreeStyleProject("snapshot");
        project.getBuildersList().add(pauseBriefly());

        QueueTaskFuture<FreeStyleBuild> future = project.scheduleBuild2(
                0, new CauseAction(new Cause.UserIdCause("alice")));
        FreeStyleBuild runningBuild = future.getStartCondition().get();
        long deadline = System.currentTimeMillis() + 5000;
        while (runningBuild.getAction(UserBuildEnvironmentSnapshot.class) == null) {
            if (System.currentTimeMillis() >= deadline) {
                throw new AssertionError("Build environment snapshot was not captured.");
            }
            Thread.sleep(10);
        }
        configureUser("alice", "USER_BUILD_TOKEN=after");

        EnvVars capturedAgain = new EnvVars();
        new UserBuildEnvironmentContributor()
                .buildEnvironmentFor(runningBuild, capturedAgain, TaskListener.NULL);
        assertEquals("before", capturedAgain.get("USER_BUILD_TOKEN"));

        jenkins.assertBuildStatusSuccess(future);
        FreeStyleBuild laterBuild = startForUser(project, "alice");
        EnvVars laterEnvironment = new EnvVars();
        new UserBuildEnvironmentContributor()
                .buildEnvironmentFor(laterBuild, laterEnvironment, TaskListener.NULL);
        assertEquals("after", laterEnvironment.get("USER_BUILD_TOKEN"));
    }

    @Test
    public void existingEnvironmentEntriesAreNotOverwritten() throws Exception {
        configureUser("alice", "USER_BUILD_TOKEN=user-value");
        FreeStyleProject project = jenkins.createFreeStyleProject("precedence");
        FreeStyleBuild build = startForUser(project, "alice");
        EnvVars environment = new EnvVars();
        environment.put("USER_BUILD_TOKEN", "job-value");

        new UserBuildEnvironmentContributor()
                .buildEnvironmentFor(build, environment, TaskListener.NULL);

        assertEquals("job-value", environment.get("USER_BUILD_TOKEN"));
    }

    @Test
    public void injectionDoesNotCreateMissingUserRecords() throws Exception {
        FreeStyleProject project = jenkins.createFreeStyleProject("missing-user");
        FreeStyleBuild build = startForUser(project, "not-a-real-record");

        assertEquals(Result.SUCCESS, build.getResult());
        assertNull(User.getById("not-a-real-record", false));
    }

    private User configureUser(String userId, String variables) throws Exception {
        User user = User.getById(userId, true);
        user.addProperty(new UserBuildEnvironmentVariables(variables));
        return user;
    }

    private FreeStyleBuild buildWithCause(String name, Cause cause) throws Exception {
        FreeStyleProject project = jenkins.createFreeStyleProject(name);
        QueueTaskFuture<FreeStyleBuild> future =
                project.scheduleBuild2(0, new CauseAction(cause));
        return jenkins.assertBuildStatusSuccess(future);
    }

    private FreeStyleBuild startForUser(FreeStyleProject project, String userId, ParametersAction... parameters)
            throws Exception {
        QueueTaskFuture<FreeStyleBuild> future;
        if (parameters.length == 0) {
            future = project.scheduleBuild2(0, new CauseAction(new Cause.UserIdCause(userId)));
        } else {
            future = project.scheduleBuild2(
                    0, parameters[0], new CauseAction(new Cause.UserIdCause(userId)));
        }
        FreeStyleBuild build = jenkins.assertBuildStatusSuccess(future);
        return build;
    }

    private static hudson.tasks.Builder echo(String... names) {
        if (Functions.isWindows()) {
            StringBuilder command = new StringBuilder("@echo off\r\n");
            for (String name : names) {
                command.append("powershell.exe -NoLogo -NoProfile -Command \"[Console]::WriteLine('")
                        .append(name)
                        .append("=' + $env:")
                        .append(name)
                        .append(")\"\r\n");
            }
            return new BatchFile(command.toString());
        }
        StringBuilder command = new StringBuilder();
        for (String name : names) {
            command.append("printf '%s=%s\\n' '")
                    .append(name)
                    .append("' \"$")
                    .append(name)
                    .append("\"\n");
        }
        return new Shell(command.toString());
    }

    private static hudson.tasks.Builder pauseBriefly() {
        return Functions.isWindows()
                ? new BatchFile("ping -n 3 127.0.0.1 >nul")
                : new Shell("sleep 2");
    }

    private static void assertLogContains(FreeStyleBuild build, String expected) throws Exception {
        String log = String.join("\n", build.getLog(1000));
        assertTrue("Expected log to contain '" + expected + "', but was:\n" + log, log.contains(expected));
    }

    private static final class MissingCauses extends Cause.UpstreamCause {
        MissingCauses(FreeStyleBuild upstream) {
            super(upstream);
        }

        @Override
        public List<Cause> getUpstreamCauses() {
            return null;
        }
    }
}
