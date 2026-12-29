## Publishing

Packages are automatically published from the `main` branch to the GitHub Package Registry.
Manually cut releases will be published to both GitHub Package Registry and Maven Central.

## Release Workflow

There are multiple GitHub Action Workflows for the different steps in the package's lifecycle:

- CI: Builds and checks incoming changes on a pull request
  - triggered on every push to a non-default branch
- CD: Publishes the Gradle artifacts to GitHub Package Registry
  - triggered only on pushes to the default branch
- Release: Publishes Gradle artifacts to Sonatype and releases them to Maven Central
  - triggered on a published GitHub release using the underlying tag as artifact version, e.g. via `git tag -m "$MESSAGE" v$(date +"%Y-%m-%dT%H-%M-%S")`

## Release secrets

The PGP signing key and the Maven Central token are not stored in GitHub. The release job builds and tests, then waits up to
15 minutes for a maintainer to deliver them with [Placet](https://github.com/gesellix/placet).
`.placet/delivery` lists which job may receive which secrets, `.placet/maintainers` who may deliver them.

To release:

1. Publish a GitHub release with a new tag, such as `v2.0.202701021530`.
2. In a checkout of this repository, run `placet deliver --tag <tag>`, check the summary, and confirm.
3. Wait until the job has finished. A version on Maven Central cannot be changed or removed.

If the wait times out, re-run the failed job and deliver again.

The secrets come from the maintainer's local vault: `gpg-signing-key` (armored), `gpg-signing-password`,
`sonatype-username` and `sonatype-password` (a [Central Portal token](https://central.sonatype.com/usertoken), not the login).
`placet vault verify` checks that all of them can be read, `placet settings check` that the repository settings fit.

The release job warns when the published signing key expires within 60 days. To extend the key, change its expiry date
(`gpg --quick-set-expire`), store the new private key in the vault, and upload the public key to
https://keys.openpgp.org and https://keyserver.ubuntu.com. The fingerprint stays the same. The job does not check the
expiry date of the Maven Central token; https://central.sonatype.com/usertoken shows it.
