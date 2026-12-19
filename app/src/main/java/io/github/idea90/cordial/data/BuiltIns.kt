package io.github.idea90.cordial.data

/** Librecord's own full themes, picked in Appearance. Each is a whole palette, some with their own font and shapes. */
object BuiltInThemes {
    private fun t(
        id: String, name: String, dark: Boolean, bg: Long, card: Long, text: Long, sub: Long,
        primary: Long, secondary: Long, tertiary: Long,
        font: String? = null, roundness: Float? = null, avatar: String? = null, server: String? = null,
    ) = ThemeSpec(
        id = id, name = name, dark = dark,
        background = bg.toInt(), card = card.toInt(), text = text.toInt(), subtext = sub.toInt(),
        primary = primary.toInt(), secondary = secondary.toInt(), tertiary = tertiary.toInt(),
        font = font, roundness = roundness, avatarShape = avatar, serverShape = server,
    )

    val all: List<ThemeSpec> = listOf(
        // Dark
        t("aurora", "Aurora", true, 0xFF0B1020, 0xFF161D35, 0xFFE6F1FF, 0xFF93A4C3, 0xFF5EEAD4, 0xFFA78BFA, 0xFFF472B6),
        t("ember", "Ember", true, 0xFF15100D, 0xFF261B15, 0xFFF6E7DA, 0xFFBFA392, 0xFFFF7A3D, 0xFFFFB547, 0xFFE8505B),
        t("neon", "Neon Nights", true, 0xFF0D0221, 0xFF1D0B3D, 0xFFF7EAFF, 0xFFB79FD8, 0xFFFF2E97, 0xFF00E5FF, 0xFFFFE45E, roundness = 0.6f),
        t("terminal", "Terminal", true, 0xFF040904, 0xFF0D180D, 0xFFB6FFB0, 0xFF5FAA5A, 0xFF39FF14, 0xFF00C853, 0xFFE6FF00,
            font = "mono", roundness = 0.15f, avatar = "square", server = "square"),
        t("deepsea", "Deep Sea", true, 0xFF04131C, 0xFF0A2533, 0xFFD9F4FF, 0xFF7FAABD, 0xFF22D3EE, 0xFF38BDF8, 0xFF2DD4BF, roundness = 1.4f),
        t("forest", "Forest", true, 0xFF0E1410, 0xFF19251C, 0xFFE3EFE3, 0xFF9AB09D, 0xFF7BC67E, 0xFFC8B575, 0xFFE09F6B),
        t("mocha", "Mocha", true, 0xFF1A1412, 0xFF2B211D, 0xFFF2E6DC, 0xFFB8A395, 0xFFD4A373, 0xFFE9C46A, 0xFFC97B63, font = "serif"),
        t("vampire", "Vampire", true, 0xFF120709, 0xFF231011, 0xFFF5E1E1, 0xFFB88F8F, 0xFFE11D48, 0xFFFB7185, 0xFFFBBF24, roundness = 0.5f),
        t("retrowave", "Retrowave", true, 0xFF1A1033, 0xFF2B1B4F, 0xFFFDE9FF, 0xFFC2A6E0, 0xFFFF6AD5, 0xFF8C5CFF, 0xFFFFD166,
            font = "condensed", roundness = 0.4f),
        t("lavender", "Lavender Haze", true, 0xFF16131F, 0xFF241F35, 0xFFEEE8FF, 0xFFA79FC2, 0xFFC4B5FD, 0xFFF0ABFC, 0xFF93C5FD, roundness = 1.5f),
        t("graphite", "Graphite", true, 0xFF101010, 0xFF1D1D1D, 0xFFEDEDED, 0xFF9A9A9A, 0xFFF5F5F5, 0xFFA3A3A3, 0xFFD4D4D4,
            roundness = 0.3f, avatar = "rounded", server = "rounded"),
        // Light
        t("paper", "Paper", false, 0xFFF5EFE3, 0xFFEAE0CC, 0xFF2B2118, 0xFF7A6A58, 0xFF8B5E34, 0xFFA0522D, 0xFF5F7A3A,
            font = "serif", roundness = 0.4f),
        t("sakura", "Sakura", false, 0xFFFFF5F7, 0xFFFCE3EA, 0xFF3A1F2B, 0xFF8C5D6E, 0xFFE0598B, 0xFFB565A7, 0xFF6FA8DC, roundness = 1.7f),
        t("glacier", "Glacier", false, 0xFFF2F7FB, 0xFFE0ECF5, 0xFF10222F, 0xFF557085, 0xFF1D7FBF, 0xFF3BA7A0, 0xFF6C63FF),
        t("lemonade", "Lemonade", false, 0xFFFFFDF0, 0xFFFFF3BF, 0xFF2E2A12, 0xFF7C7445, 0xFFC28A00, 0xFF2E9E6B, 0xFFE4572E, roundness = 1.3f),
        t("mint", "Mint", false, 0xFFF1FBF6, 0xFFDCF2E7, 0xFF12291F, 0xFF557A69, 0xFF10A37F, 0xFF3D8BFD, 0xFFF59E0B),
    )
}

/** Plugins that come with Librecord, off until you turn them on. They're also examples of the format. */
object BuiltInPlugins {
    private val sources = listOf(
        """
        /* @librecord {
          "librecord": 1,
          "id": "librecord.read-all",
          "name": "Read all",
          "author": "Librecord",
          "version": "1.0",
          "description": "Adds a Read all button to the home screen that marks every server and DM as read, and a Read server button in chats.",
          "permissions": ["read_state"]
        } */
        lc.addButton({
          id: 'read-all', slot: 'home', label: 'Read all', icon: 'check',
          onClick: function () {
            var n = lc.markAllRead();
            lc.toast(n === 0 ? 'Nothing unread.' : 'Marked ' + n + (n === 1 ? ' chat' : ' chats') + ' as read.');
          }
        });
        lc.addButton({
          id: 'read-here', slot: 'chat', label: 'Read server', icon: 'check',
          onClick: function (ctx) {
            if (ctx.guildId) {
              var n = lc.markAllRead(ctx.guildId);
              lc.toast(n === 0 ? 'Nothing unread here.' : 'Marked ' + n + ' channels as read.');
            } else {
              lc.markRead(ctx.channelId);
              lc.toast('Marked as read.');
            }
          }
        });
        """,
        """
        /* @librecord {
          "librecord": 1,
          "id": "librecord.notes",
          "name": "Quick notes",
          "author": "Librecord",
          "version": "1.0",
          "description": "A notes page of its own. Add notes there, or save any message to it from the message menu. Notes stay on this phone.",
          "permissions": ["messages.read"]
        } */
        function notes() {
          try { return JSON.parse(lc.storage.get('notes') || '[]'); } catch (e) { return []; }
        }
        function save(list) { lc.storage.set('notes', JSON.stringify(list.slice(0, 200))); }
        var draft = '';
        lc.addPage({
          id: 'main', title: 'Quick notes',
          render: function () {
            var list = notes();
            var cards = list.map(function (n, i) {
              return { type: 'card', children: [
                { type: 'text', text: n.text },
                { type: 'row', children: [
                  { type: 'text', text: n.from ? 'From ' + n.from : 'Your note', style: 'muted' },
                  { type: 'button', label: 'Delete', style: 'text', onClick: function () { var l = notes(); l.splice(i, 1); save(l); } }
                ] }
              ] };
            });
            return [
              { type: 'input', key: 'draft', label: 'New note', value: draft, multiline: true, onChange: function (v) { draft = v; } },
              { type: 'button', label: 'Add note', style: 'primary', onClick: function () {
                  if (draft.trim()) { var l = notes(); l.unshift({ text: draft.trim() }); save(l); draft = ''; }
              } },
              { type: 'divider' }
            ].concat(cards.length ? cards : [{ type: 'text', text: 'No notes yet.', style: 'muted' }]);
          }
        });
        lc.addButton({ id: 'open', slot: 'home', label: 'Notes', icon: 'note', onClick: function () { lc.openPage('main'); } });
        lc.addButton({
          id: 'save', slot: 'message', label: 'Add to Quick notes', icon: 'note',
          onClick: function (ctx) {
            if (!ctx.message) return;
            var l = notes();
            l.unshift({ text: ctx.message.content || '(no text)', from: ctx.message.author ? ctx.message.author.name : '' });
            save(l);
            lc.toast('Added to Quick notes.');
          }
        });
        """,
        """
        {
          "librecord": 1,
          "id": "librecord.text-shortcuts",
          "name": "Text shortcuts",
          "author": "Librecord",
          "version": "1.0",
          "description": "Type a shortcut and it's sent as the full thing. Try :shrug:, :tableflip:, :unflip:, :lenny:, :check: or :arrow:.",
          "replacements": {
            ":shrug:": "¯\\\\\\_(ツ)\\_/¯",
            ":tableflip:": "(╯°□°)╯︵ ┻━┻",
            ":unflip:": "┬─┬ノ( º _ ºノ)",
            ":lenny:": "( ͡° ͜ʖ ͡°)",
            ":disapprove:": "ಠ_ಠ",
            ":sparkles:": "✨",
            ":check:": "✔",
            ":arrow:": "→"
          }
        }
        """,
        """
        {
          "librecord": 1,
          "id": "librecord.pixel",
          "name": "Pixel",
          "author": "Librecord",
          "version": "1.0",
          "description": "Sharp corners, square avatars and a monospace font, like an old computer.",
          "look": { "font": "mono", "roundness": 0, "avatarShape": "square", "serverShape": "square" }
        }
        """,
        """
        {
          "librecord": 1,
          "id": "librecord.bubbly",
          "name": "Bubbly",
          "author": "Librecord",
          "version": "1.0",
          "description": "Chat bubbles, extra round corners and more room between messages.",
          "look": { "messageStyle": "bubbles", "roundness": 1.8, "avatarShape": "circle", "serverShape": "circle", "spacing": 1.3 }
        }
        """,
        """
        {
          "librecord": 1,
          "id": "librecord.focus",
          "name": "Focus",
          "author": "Librecord",
          "version": "1.0",
          "description": "Calmer chats: no typing line and names in one color, in a compact layout.",
          "look": { "messageStyle": "compact" },
          "tweaks": { "hideTyping": true, "plainNames": true }
        }
        """,
        """
        {
          "librecord": 1,
          "id": "librecord.reactions-chaos",
          "name": "Chaos reactions",
          "author": "Librecord",
          "version": "1.0",
          "description": "Swaps your quick reactions for 💀 😭 🔥 🙏 🫡 👀.",
          "reactions": ["💀", "😭", "🔥", "🙏", "🫡", "👀"]
        }
        """,
        """
        {
          "librecord": 1,
          "id": "librecord.candy",
          "name": "Candy themes",
          "author": "Librecord",
          "version": "1.0",
          "description": "Two sweet themes. Turn this on, then pick them in Appearance.",
          "themes": [
            { "id": "bubblegum", "name": "Bubblegum", "dark": false, "background": "#FFF0FA", "card": "#FFDDF1",
              "text": "#3B1236", "subtext": "#8E5A87", "primary": "#FF4FB8", "secondary": "#4FC3FF", "tertiary": "#FFC94F",
              "roundness": 1.8 },
            { "id": "cotton-candy", "name": "Cotton Candy", "dark": true, "background": "#1B1530", "card": "#2A2148",
              "text": "#FFEFFD", "subtext": "#C5B3DA", "primary": "#FF9AD5", "secondary": "#8FD3FF", "tertiary": "#FFE38F",
              "roundness": 1.6 }
          ]
        }
        """,
    )

    val all: List<Plugin> by lazy { sources.mapNotNull { runCatching { PluginFormat.parse(it.trimIndent(), builtIn = true) }.getOrNull() } }
}
