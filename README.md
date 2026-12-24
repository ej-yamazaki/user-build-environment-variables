# User Build Environment Variables

A self-contained Jenkins plugin that adds environment variables from a user's profile to builds that
user explicitly starts. It applies without changes to Freestyle or Pipeline jobs.

## Compatibility

- Jenkins 2.568.3 or newer
- Java 21 or newer (Java 25 is used for development here)
- Apache Maven 3.9.11, bootstrapped by Maven Wrapper 3.3.4
- No runtime plugin dependencies

The Jenkins parent POM, plugin dependencies, and Maven are downloaded only from Maven Central and the
official Jenkins repository.

## Build

From a fresh checkout, run:

```powershell
.\mvnw.cmd clean package
```

Java must be installed and `JAVA_HOME` must point to that JDK; no global Maven installation is
needed. Maven
dependencies are stored in `.m2\repository` inside the project. The wrapper's Maven distribution
cache uses its standard Maven Wrapper location under the user's home and is excluded from the project;
all downloaded files remain outside source control.

The installable artifact is generated at `target\user-build-environment-variables.hpi`.

## Test

```powershell
.\mvnw.cmd test
```

Tests exercise parsing, persistence, Freestyle and Pipeline environment injection, trigger semantics,
precedence, concurrent users, and build snapshots.

## Run a local Jenkins

```powershell
$env:JENKINS_HOME = "$PWD\target\jenkins-dev-home"
.\mvnw.cmd hpi:run "-Dport=8080" "-Djenkins.install.runSetupWizard=false"
```

This controller and its data are isolated under `target`, which is ignored by Git. It does not use or
modify an existing production Jenkins home. Open <http://localhost:8080/>, then sign in or use the
development controller's configured security mode before testing.

## Configure a user

Open a user's profile, choose **Preferences**, and edit **Build Environment Variables**.
Enter one assignment per line, for example:

```text
ELY_RZLIC_PRODUCT_VERSION=12
MY_BUILD_OPTION=enabled
```

Empty values are valid. Values after the first `=` are preserved. Blank lines and lines beginning
with `#` are ignored. Names must match `[A-Za-z_][A-Za-z0-9_]*`; malformed and duplicate names are
rejected (including case-only duplicates).

## Initiator and precedence behavior

Direct `UserIdCause` build causes contribute variables. For downstream builds, the plugin follows
`UpstreamCause.getUpstreamCauses()` through nested upstream cause chains without changing the
downstream jobs. Timer and SCM causes do not contribute a user. The current authentication context is
never inferred.

Variables are applied only when exactly one distinct initiating user is found. Repeated references to
the same user are accepted, while conflicting users or no identifiable user produce no user-specific
variables. Missing upstream cause data is ignored safely. Jenkins' stored cause chain is preferred;
upstream build records are consulted only when Jenkins marks the embedded chain as truncated or the
embedded list is malformed.

At run start, the plugin captures a run-local snapshot, so later profile changes do not affect that
run while subsequent builds receive current settings. Existing environment entries are not
overwritten. If a build parameter actually contributes an environment variable with the same name,
the user variable is skipped and the parameter retains precedence. Other existing environment
entries are preserved but are not reported as parameter overrides. Pipeline `environment` handling
and later contributors can still apply their normal Jenkins precedence after this extension point
runs.

When at least one user-defined variable is applied or overridden by a build parameter, the build log
reports the initiating user and the affected variable names. Empty applied values are marked
`(empty)`, and configured values are never included in this report. Builds with no applicable
user-defined variables produce no report.

## Install

Upload `target\user-build-environment-variables.hpi` from **Manage Jenkins > Plugins > Advanced
settings > Deploy Plugin**, then restart Jenkins if prompted.

## Security and limitations

These values are configuration, not credentials or a secret store. They are stored in the user
configuration and snapshotted in the build record. Do not place secrets in them. Profile editing
continues to use Jenkins' existing user authorization rules.

Variables can influence arbitrary build behavior. Only trusted users with an appropriate Jenkins
profile permission should be allowed to edit them. A reserved or already-defined Jenkins/job variable
is not overwritten. Build launchers and downstream tools ultimately determine the exact handling of
environment name casing on their operating systems.

The plugin does not apply values to automated triggers without an identifiable human initiator,
manage groups or inheritance, or store credentials. Upstream history that has been deleted or is
otherwise unavailable cannot provide an initiating user.
