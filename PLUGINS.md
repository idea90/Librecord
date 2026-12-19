# Librecord plugins

Plugins change how Librecord looks and works without changing the app. A plugin is one small JSON file
(64 KB at most). Add it in **Settings → Plugins → Add**, from a file or by pasting the text, and turn it on or off there.

A plugin is only settings. It can't run code, go online, or read your messages or sign-in, so a plugin
someone sends you can't take over your account.

## What a plugin can do

- **themes**: whole color themes, picked in Appearance (they show with a ✦ while the plugin is on).
- **look**: font, roundness, avatar and server icon shapes, message layout, spacing and app size.
  While the plugin is on, these win over your own Appearance settings.
- **reactions**: up to 8 quick reactions.
- **replacements**: text shortcuts. What you type on the left is sent as the right. Code in `backticks` is left alone.
- **tweaks**: `hideTyping` (no "is typing" line) and `plainNames` (names without role colors).

When two plugins change the same thing, the one lower in the list wins.

## Example

```json
{
  "librecord": 1,
  "id": "my-plugin",
  "name": "My plugin",
  "author": "you",
  "version": "1.0",
  "description": "What it does.",
  "themes": [
    { "id": "night", "name": "Night", "dark": true,
      "background": "#101418", "card": "#1A2028",
      "text": "#E8ECF2", "subtext": "#8C96A5",
      "primary": "#FF8A3D", "secondary": "#3DD6FF", "tertiary": "#FFD23D",
      "outline": "#2E3642", "link": "#3DD6FF", "mention": "#FFC59E",
      "font": "rounded", "roundness": 1.2, "avatarShape": "rounded", "serverShape": "circle" }
  ],
  "look": { "messageStyle": "bubbles", "avatarShape": "rounded", "spacing": 1.2 },
  "reactions": ["🔥", "💯", "😂", "👀"],
  "replacements": { ":wave:": "👋 hey!" },
  "tweaks": { "hideTyping": false, "plainNames": false }
}
```

Only `librecord` (the format version, now 1), `id` and `name` are needed. In a theme, only `background` and
`primary` are needed; other colors are worked out from them, and `dark` is guessed from the background.

| Setting | Values |
| --- | --- |
| `id` | lowercase letters, numbers, `.`, `_`, `-` |
| colors | `#RGB`, `#RRGGBB` or `#AARRGGBB` |
| `font` | `default`, `rounded`, `condensed`, `serif`, `mono` |
| `roundness` | 0 (square) to 2 (very round) |
| `avatarShape` | `circle`, `rounded`, `square` |
| `serverShape` | `morph`, `circle`, `rounded`, `square` |
| `messageStyle` | `cozy`, `compact`, `bubbles` |
| `avatarSize` | 28 to 52 |
| `spacing` | 0.3 to 2 |
| `uiSize` | `compact`, `default`, `comfortable` |

**Share my look** on the Plugins screen turns your current colors and Appearance settings into a plugin to send to a friend.
