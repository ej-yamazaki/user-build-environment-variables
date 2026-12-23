package io.jenkins.plugins.userbuildenv;

import hudson.EnvVars;
import hudson.Extension;
import hudson.model.Cause;
import hudson.model.EnvironmentContributor;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.User;
import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Extension
public class UserBuildEnvironmentContributor extends EnvironmentContributor {
    @SuppressWarnings({"rawtypes", "unchecked"})
    @Override
    public void buildEnvironmentFor(Run run, EnvVars envs, TaskListener listener)
            throws IOException, InterruptedException {
        Map<String, String> variables = snapshotFor(run);
        variables.forEach(envs::putIfAbsent);
    }

    static Map<String, String> captureSnapshot(Run<?, ?> run) {
        return snapshotFor(run);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Map<String, String> snapshotFor(Run run) {
        synchronized (run) {
            UserBuildEnvironmentSnapshot snapshot = run.getAction(UserBuildEnvironmentSnapshot.class);
            if (snapshot == null) {
                snapshot = new UserBuildEnvironmentSnapshot(loadVariables(run));
                run.addAction(snapshot);
            }
            return snapshot.getVariables();
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Map<String, String> loadVariables(Run run) {
        String userId = findInitiatingUserId(run.getCauses());
        if (userId == null) {
            return Map.of();
        }

        User user = User.getById(userId, false);
        if (user == null) {
            return Map.of();
        }
        UserBuildEnvironmentVariables property = user.getProperty(UserBuildEnvironmentVariables.class);
        return property == null ? Map.of() : property.getParsedVariables();
    }

    static String findInitiatingUserId(List<? extends Cause> causes) {
        Set<String> userIds = new LinkedHashSet<>();
        Set<Cause> visitedCauses = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Run<?, ?>> visitedRuns = Collections.newSetFromMap(new IdentityHashMap<>());
        collectUserIds(causes, userIds, visitedCauses, visitedRuns);
        return userIds.size() == 1 ? userIds.iterator().next() : null;
    }

    private static void collectUserIds(
            List<? extends Cause> causes,
            Set<String> userIds,
            Set<Cause> visitedCauses,
            Set<Run<?, ?>> visitedRuns) {
        if (causes == null) {
            return;
        }
        for (Cause cause : causes) {
            collectUserIds(cause, userIds, visitedCauses, visitedRuns);
        }
    }

    private static void collectUserIds(
            Cause cause,
            Set<String> userIds,
            Set<Cause> visitedCauses,
            Set<Run<?, ?>> visitedRuns) {
        if (cause == null || !visitedCauses.add(cause)) {
            return;
        }
        if (cause instanceof Cause.UserIdCause userIdCause) {
            String userId = userIdCause.getUserId();
            if (userId != null && !userId.isEmpty()) {
                userIds.add(userId);
            }
            return;
        }
        if (!(cause instanceof Cause.UpstreamCause upstreamCause)) {
            return;
        }

        List<Cause> upstreamCauses = upstreamCause.getUpstreamCauses();
        if (upstreamCauses == null) {
            collectFromUpstreamRun(upstreamCause, userIds, visitedCauses, visitedRuns);
            return;
        }

        for (Cause upstream : upstreamCauses) {
            if (upstream instanceof Cause.UpstreamCause.DeeplyNestedUpstreamCause) {
                collectFromUpstreamRun(upstreamCause, userIds, visitedCauses, visitedRuns);
            } else {
                collectUserIds(upstream, userIds, visitedCauses, visitedRuns);
            }
        }
    }

    private static void collectFromUpstreamRun(
            Cause.UpstreamCause upstreamCause,
            Set<String> userIds,
            Set<Cause> visitedCauses,
            Set<Run<?, ?>> visitedRuns) {
        Run<?, ?> upstreamRun = upstreamCause.getUpstreamRun();
        if (upstreamRun != null && visitedRuns.add(upstreamRun)) {
            collectUserIds(upstreamRun.getCauses(), userIds, visitedCauses, visitedRuns);
        }
    }
}
