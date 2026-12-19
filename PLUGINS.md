# Librecord plugins

Plugins change how Librecord looks and works without changing the app. A plugin is one small file
(256 KB at most): a JSON file of settings, or a `.js` file with a script. Add it in **Settings → Plugins → Add**, from a file or by pasting the text, and turn it on or off there.

## Scripts

A script plugin is a `.js` file. It starts with its settings in a comment, then JavaScript:

```js
/* @librecord {
  "librecord": 1,
  "id": "read-all",
  "name": "Read all",
  "permissions": ["read_state"]
} */
lc.addButton({
  id: 'read-all', slot: 'home', label: 'Read all', icon: 'check',
  onClick: function () {
    var n = lc.markAllRead();
    lc.toast('Marked ' + n + ' chats as read.');
  }
});
```

(A JSON plugin can also carry its script in a `"script"` field.)

Scripts talk to Librecord only through `lc`. Some parts need a permission listed in `"permissions"`,
which people see before they add the plugin.

| Call | Needs |
| --- | --- |
| `lc.addButton({ id, slot, label, icon, onClick })`: slots `home` (icons beside the home screen's header, or one plugin menu when there are 3 or more), `chat` (in a chat's ⋮ menu; gets `{ channelId, guildId }`), `message` (in a message's menu; gets `{ message }`) | nothing |
| `lc.addPage({ id, title, render })`, `lc.openPage(id)`, `lc.refresh()` | nothing |
| `lc.toast(text)`, `lc.log(...)`, `lc.me()`, `lc.openChannel(id)`, `lc.setTimeout(fn, ms)` | nothing |
| `lc.storage.get(key)`, `lc.storage.set(key, text)`, `lc.storage.keys()` (64 KB per plugin) | nothing |
| `lc.guilds()`, `lc.channels(guildId)`, `lc.dms()`, `lc.unread()`, `lc.messages(channelId)`, `lc.on('message', fn)` | `messages.read` |
| `lc.markRead(channelId)`, `lc.markChannelsRead([ids])`, `lc.markAllRead(guildId?)` | `read_state` |
| `lc.send(channelId, text)` (5 a minute) | `messages.send` |
| `lc.on('send', function (text, channelId) { return newText; })` | `composer` |
| `lc.fetch(url, { method, headers, body })` gives `{ status, ok, text }` | each website listed in `"network"` |

Messages look like `{ id, channelId, guildId, content, timestamp, author: { id, name, username, bot }, mine, pingsMe,
mentionsYou, mentionsEveryone, attachments }`. `pingsMe` is true when it pings you the way Librecord's mention badges count it:
by name, a reply ping, @everyone or one of your roles.

`lc.channels(guildId)` includes threads, with `thread: true`, and each chat has `unread`, `mentions` and `muted`.

A page's `render` returns a list of parts that Librecord draws itself:
`{ type: 'text', text, style: 'title' | 'heading' | 'body' | 'small' | 'muted' }`,
`{ type: 'button', label, style: 'primary' | 'tonal' | 'text', onClick }`,
`{ type: 'switch', label, checked, onChange }`, `{ type: 'input', key, label, value, multiline, onChange }`,
`{ type: 'row' | 'column' | 'card', children }`, `{ type: 'divider' }` and `{ type: 'spacer' }`.
After a button or switch, the page is drawn again. Button icons: check, star, bell, mute, bookmark, edit, note,
link, copy, chat, people, person, pin, alarm, translate, mail, lock, eye, palette, download, emoji, megaphone.

## Safety

A plugin may come from a stranger, so it gets only what it asks for, and never the keys to your account:

- Scripts run in Mozilla Rhino with only JavaScript's own objects. There's no `java`, `Packages` or any other way
  into Android, files, other apps or Librecord's code; every Java class is refused.
- The sign-in token is never given to plugin code, in any form. Discord is reached only through Librecord's own
  calls above, and plugins can't reach Discord's sites directly. Anything shaped like a token is blanked out of
  messages a plugin reads, and a message or web request holding your token is blocked.
- Each call has a time and stack limit, so a stuck script is stopped, not the app. A plugin with too many
  problems is turned off. Sending, read marks, toasts, timers and web requests are rate-limited.
- Web requests go only to the websites the plugin listed, over https, without cookies or redirects.
- Before a plugin is added, Librecord asks "Are you sure you want to add this?" and lists every permission and
  website. It warns harder when a plugin can read messages and reach the internet, and when the file holds
  something that looks like a Discord token.

- Settings are read as JSON into fixed fields. No field can name a file or an Android permission.
- Every value is checked: ids, sizes, counts, number ranges and fixed word lists. Anything else is refused
  with a reason.
- Shortcuts must look like `:name:`, so normal words can't be swapped behind your back, and what they turn
  into can't hold links, invites, `@everyone`, `@here` or mentions.
- Themes must keep text readable. Text too close to its background is replaced with a readable color, and a
  primary color you can't see is refused, so a theme can't lock you out of the app.
- The file is kept in Librecord's private storage.

## What a plugin can do

- **themes**: whole color themes, picked in Appearance (they show with a ✦ while the plugin is on).
- **look**: font, roundness, avatar and server icon shapes, message layout, spacing and app size.
  While the plugin is on, these win over your own Appearance settings.
- **reactions**: up to 8 quick reactions.
- **replacements**: text shortcuts like `:shrug:`. What you type on the left is sent as the right, up to 200
  characters on one line, with no links or mentions. Code in `backticks` is left alone.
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
