## Instructions for packaging

> **Note:** As of version 2.6+, owlcms-firmata is distributed as a jar file only. The OWLCMS Control Panel (version 3.0+) handles Java runtime management automatically.

### Prerequisites

1. Checkout the repositories as peers (side-by-side in the same parent directory):
   ```bash
   cd ~/git  # or your preferred location
   git clone https://github.com/owlcms/firmata.git
   git clone https://github.com/jflamy/firmata4j.git
   cd firmata4j
   git checkout webserial
   ```
   The directory structure should be:
   ```
   parent-directory/
     firmata/
     firmata4j/         # on webserial branch
   ```
2. Make sure you have installed Maven (mvn) and that it is on the PATH
3. Install the GitHub CLI (`gh`) for creating releases

### Release Process

1. Set the version number in the `VERSION` line at the top of `release.sh` (for example `2.9.1`, or `2.9.1-rc01` for a prerelease)
   - The version can also be given on the command line instead: `./release.sh 2.9.1`
   - Nothing else sets the version of a release. The `revision` property in `pom.xml` is only used by development builds.

2. Update the `ReleaseNotes.md` file with changes for this version

3. If device configuration files in `diagrams/` have changed, run:
   ```bash
   cd dist && ./syncXLSX.sh
   ```

4. Commit and push all other changes. `release.sh` stops if any file other than `release.sh` and `ReleaseNotes.md` is modified; it commits and pushes these two itself.

5. Open a shell in the repository root and run `./release.sh`. It starts the release workflow on GitHub and waits for it to finish. The workflow
   - compiles the firmata4j library
   - compiles an "uberjar" archive containing all dependencies
   - creates a GitHub release with the jar file

### Development

For local development, device configuration files should be in `src/main/resources/devices/`. 
These are bundled into the jar and auto-extracted to the user's config directory on first run.

To sync config files from `diagrams/` to resources:
```bash
cd dist && ./syncXLSX.sh
```
