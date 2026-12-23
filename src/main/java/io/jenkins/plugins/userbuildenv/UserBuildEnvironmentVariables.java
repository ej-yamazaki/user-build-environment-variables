package io.jenkins.plugins.userbuildenv;

import hudson.Extension;
import hudson.model.Descriptor.FormException;
import hudson.model.User;
import hudson.model.UserProperty;
import hudson.model.UserPropertyDescriptor;
import hudson.model.userproperty.UserPropertyCategory;
import hudson.util.FormValidation;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.sf.json.JSONObject;
import org.kohsuke.stapler.QueryParameter;
import org.kohsuke.stapler.StaplerRequest2;

public class UserBuildEnvironmentVariables extends UserProperty {
    private static final Pattern VARIABLE_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    private final String variables;

    public UserBuildEnvironmentVariables(String variables) {
        parseVariables(variables);
        this.variables = variables;
    }

    public String getVariables() {
        return variables;
    }

    public Map<String, String> getParsedVariables() {
        return parseVariables(variables);
    }

    static Map<String, String> parseVariables(String text) {
        String source = text == null ? "" : text;
        LinkedHashMap<String, String> variables = new LinkedHashMap<>();
        Map<String, String> namesByFoldedName = new LinkedHashMap<>();
        String[] lines = source.split("\\R", -1);
        for (int index = 0; index < lines.length; index++) {
            String line = lines[index];
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            int separator = line.indexOf('=');
            if (separator < 0) {
                throw new IllegalArgumentException("Line " + (index + 1) + " must contain NAME=VALUE.");
            }

            String name = line.substring(0, separator);
            if (!VARIABLE_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException(
                        "Line " + (index + 1) + " has invalid environment variable name '" + name + "'.");
            }

            String foldedName = name.toLowerCase(Locale.ROOT);
            String duplicate = namesByFoldedName.putIfAbsent(foldedName, name);
            if (duplicate != null) {
                throw new IllegalArgumentException(
                        "Line " + (index + 1) + " duplicates environment variable '" + duplicate + "'.");
            }
            variables.put(name, line.substring(separator + 1));
        }
        return Collections.unmodifiableMap(variables);
    }

    @Extension
    public static class DescriptorImpl extends UserPropertyDescriptor {
        @Override
        public UserProperty newInstance(User user) {
            return new UserBuildEnvironmentVariables("");
        }

        @Override
        public UserProperty newInstance(StaplerRequest2 req, JSONObject formData) throws FormException {
            String value = formData.optString("variables", "");
            try {
                return new UserBuildEnvironmentVariables(value);
            } catch (IllegalArgumentException e) {
                throw new FormException(e.getMessage(), e, "variables");
            }
        }

        @Override
        public String getDisplayName() {
            return "Build Environment Variables";
        }

        @Override
        public String getDescription() {
            return "Environment variables added to builds you explicitly initiate.";
        }

        @Override
        public UserPropertyCategory getUserPropertyCategory() {
            return UserPropertyCategory.get(UserPropertyCategory.Preferences.class);
        }

        public FormValidation doCheckVariables(@QueryParameter String value) {
            try {
                parseVariables(value);
                return FormValidation.ok();
            } catch (IllegalArgumentException e) {
                return FormValidation.error(e.getMessage());
            }
        }
    }
}
