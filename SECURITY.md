# Security

## Reporting a problem
Please open an issue in this repository (don't include passwords or server addresses). For anything sensitive, ask for a private contact in the issue first.

## How the app protects you
- **Passwords:** encrypted with a key in the Android Keystore, never stored or shown in plain text.
- **No back end:** the app talks only to the IPTV server you add and the picture links it supplies. No analytics, adverts or tracking.
- **Interface isolation:** the interface is served from inside the app; it can't navigate to other websites, and its network requests go through a small proxy in the app that only allows GET requests to http/https addresses.
- **Player:** LibVLC (VideoLAN), given only http/https stream addresses.
- **Plain http:** allowed because many IPTV services only offer http. Logins to such services travel unencrypted, as with any IPTV app.
- **Updates:** the app checks this repository's latest release through the GitHub API and only downloads from this repository's Releases address. Android's installer only accepts the update if it's signed with the same key as the installed app, so a swapped or tampered file is rejected. The downloaded file is shared only with the installer, through a private file provider.
- **Builds:** made by GitHub Actions from this source, with actions pinned to exact commits. Semgrep scans every push, Dependabot tracks component updates, and an SBOM (list of components) is attached to every release. The signing key exists only as a repository secret.
