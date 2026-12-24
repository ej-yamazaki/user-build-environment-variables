package io.jenkins.plugins.userbuildenv;

import hudson.EnvVars;
import hudson.Extension;
import hudson.model.Cause;
import hudson.model.EnvironmentContributor;
import hudson.model.ParameterValue;
import hudson.model.ParametersAction;
import hudson.model.Run;
import hudson.model.TaskListener;
import hudson.model.User;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Extension
public class UserBuildEnvironmentContributor extends EnvironmentContributor {
    private static final String LOG_PREFIX = "[UserBuildEnvironment] ";

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Override
    public void buildEnvironmentFor(Run run, EnvVars envs, TaskListener listener)
            throws IOException, InterruptedException {
        UserBuildEnvironmentSnapshot snapshot = snapshotFor(run);
        if (snapshot.getVariables().isEmpty()) {
            return;
        }

        Set<String> parameterVariables = findParameterVariables(run);
        List<Map.Entry<String, String>> applied = new ArrayList<>();
        List<String> overridden = new ArrayList<>();
        for (Map.Entry<String, String> variable : snapshot.getVariables().entrySet()) {
            if (parameterVariables.contains(fold(variable.getKey()))) {
                overridden.add(variable.getKey());
            } else if (envs.putIfAbsent(variable.getKey(), variable.getValue()) == null) {
                applied.add(variable);
            }
        }
        logApplication(listener, snapshot, applied, overridden);
    }

    static Map<String, String> captureSnapshot(Run<?, ?> run) {
        return snapshotFor(run).getVariables();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static UserBuildEnvironmentSnapshot snapshotFor(Run run) {
        synchronized (run) {
            UserBuildEnvironmentSnapshot snapshot = run.getAction(UserBuildEnvironmentSnapshot.class);
            if (snapshot == null) {
                String userId = findInitiatingUserId(run.getCauses());
                snapshot = new UserBuildEnvironmentSnapshot(userId, loadVariables(userId));
                run.addAction(snapshot);
            }
            return snapshot;
        }
    }

    private static Map<String, String> loadVariables(String userId) {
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

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Set<String> findParameterVariables(Run run) {
        Set<String> names = new LinkedHashSet<>();
        for (ParametersAction action : (List<ParametersAction>) run.getActions(ParametersAction.class)) {
            for (ParameterValue parameter : action.getParameters()) {
                EnvVars contributed = new EnvVars();
                parameter.buildEnvironment(run, contributed);
                contributed.keySet().stream().map(UserBuildEnvironmentContributor::fold).forEach(names::add);
            }
        }
        return names;
    }

    private static void logApplication(
            TaskListener listener,
            UserBuildEnvironmentSnapshot snapshot,
            List<Map.Entry<String, String>> applied,
            List<String> overridden) {
        if (listener == null
                || listener == TaskListener.NULL
                || (applied.isEmpty() && overridden.isEmpty())
                || !snapshot.markLogged()) {
            return;
        }

        PrintStream logger = listener.getLogger();
        logger.println(LOG_PREFIX + "User: " + snapshot.getUserId());
        if (!applied.isEmpty()) {
            logger.println(LOG_PREFIX + "Applied:");
            for (Map.Entry<String, String> variable : applied) {
                logger.println(
                        LOG_PREFIX + "  " + variable.getKey()
                                + (variable.getValue().isEmpty() ? " (empty)" : ""));
            }
        }
        if (!overridden.isEmpty()) {
            logger.println(LOG_PREFIX + "Overridden by build parameters:");
            overridden.forEach(variable -> logger.println(LOG_PREFIX + "  " + variable));
        }
    }

    private static String fold(String name) {
        return name.toLowerCase(Locale.ROOT);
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
