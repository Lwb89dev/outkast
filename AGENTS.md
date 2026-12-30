# Instructions for agents

## Publishing to Zapstore

Use the **zsp skill** (`zapstore-publish`) for anything about Zapstore: `zsp`, `zapstore.yaml`, or the
"Publish latest release to Zapstore" workflow. If your tool does not list it, read it from the source, at the
version of `zsp` in use: <https://github.com/zapstore/zsp/blob/v2.0.1/SKILL.md>.

Publish only when the user asks. Where the skill and this file disagree, this file wins:

- **Do not build or sign.** Skip `./gradlew assembleRelease` and `hotbox sign`. The APK is the `altRelease` one that
  the "Release from tag" workflow builds, signs and attaches to the GitHub release when a `v*` tag is pushed.
- **Wait for that release.** If the tag has no GitHub release yet, say so and stop; never publish a local APK.
- **`zapstore.yaml` has no `release_source` on purpose.** The APK comes from the GitHub release of `repository`. Do
  not add one, and do not stop because it is missing.
- **Publish with the workflow** "Manual: Publish latest release to Zapstore", which also records the source commit
  of the tag. A bare `zsp publish -q` leaves it out.
