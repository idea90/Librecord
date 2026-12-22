# Librecord

A Discord client for Android with its own look: flat, dark and blue, built with Jetpack Compose.

**Heads-up:** Discord's terms don't allow third-party clients. Using Librecord with your account could get it banned.

## What it does
- Sign in inside the app with email or phone and password, including two-factor codes (authenticator, text or backup code). If Discord asks for a captcha, a small captcha check shows in the app. A token sign-in is there as a fallback.
- Servers on the left, channels and categories beside them, direct messages and group chats.
- Messages arrive live over Discord's gateway. Unread dots for channels, servers and DMs.
- Send, reply, edit and delete your messages, attach files (up to 10 MB), react, and see typing.
- Markdown: bold, italic, underline, strike, spoilers, code, code blocks, quotes, headings, links, mentions and custom emoji.
- Images, files, link embeds and a zoomable image viewer.
- 16 full themes (Aurora, Neon Nights, Terminal, Paper, Sakura and more), some with their own font and shapes.
- Plugins: themes, looks and text shortcuts, plus sandboxed JavaScript plugins that add their own buttons, pages and tools (like Quick notes), without ever seeing your token. See [PLUGINS.md](PLUGINS.md).

- Moderation: kick, ban (with message cleanup), timeout, change someone's roles and nickname, and a bans list to unban.
- Server settings: name, description and default notifications; create, edit and delete channels, categories and roles, with role colors, permissions and per-channel permission overrides. Create your own server too. Icon and banner, reordering, audit log, AutoMod rules and webhooks.
- Schedule messages to send later (kept on the phone and sent on time, even with the app closed), and super reactions.

Not yet: voice and video calls.

## Building
GitHub Actions builds the APK on every push to `main` and puts it in the `latest` release as `Librecord.apk`.
Locally: `./gradlew assembleRelease` (JDK 17 and the Android SDK).

Releases are signed with a private key kept in GitHub Secrets (`sign-release.sh`). `app/cordial.keystore` is only a public test key for local builds and pull requests; those don't install over a release.
