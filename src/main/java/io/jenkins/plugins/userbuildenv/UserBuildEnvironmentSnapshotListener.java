package io.jenkins.plugins.userbuildenv;

import hudson.Extension;
import hudson.model.Run;
import hudson.model.listeners.RunListener;

@Extension
public class UserBuildEnvironmentSnapshotListener extends RunListener<Run<?, ?>> {
    @Override
    public void onInitialize(Run<?, ?> run) {
        UserBuildEnvironmentContributor.captureSnapshot(run);
    }
}
