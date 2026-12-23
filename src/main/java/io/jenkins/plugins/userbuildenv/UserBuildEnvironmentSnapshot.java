package io.jenkins.plugins.userbuildenv;

import hudson.model.InvisibleAction;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

final class UserBuildEnvironmentSnapshot extends InvisibleAction {
    private final Map<String, String> variables;

    UserBuildEnvironmentSnapshot(Map<String, String> variables) {
        this.variables = Collections.unmodifiableMap(new LinkedHashMap<>(variables));
    }

    Map<String, String> getVariables() {
        return variables;
    }
}
