package io.jenkins.plugins.userbuildenv;

import hudson.model.InvisibleAction;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class UserBuildEnvironmentSnapshot extends InvisibleAction {
    private final String userId;
    private final Map<String, String> variables;
    private boolean logged;

    UserBuildEnvironmentSnapshot(String userId, Map<String, String> variables) {
        this.userId = userId;
        this.variables = Collections.unmodifiableMap(new LinkedHashMap<>(variables));
    }

    String getUserId() {
        return userId;
    }

    Map<String, String> getVariables() {
        return variables;
    }

    synchronized boolean markLogged() {
        if (logged) {
            return false;
        }
        logged = true;
        return true;
    }
}
