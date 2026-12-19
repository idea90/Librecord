/* @librecord {
  "librecord": 1,
  "id": "clear-pings",
  "name": "Clear pings",
  "author": "Librecord",
  "version": "1.0",
  "description": "A Clear pings button on the home screen and in chats. One tap marks every server channel and thread that pinged you as read, in all your servers at once. DMs are left alone.",
  "permissions": ["messages.read", "read_state"]
} */

function plural(n, one, many) { return n + ' ' + (n === 1 ? one : many); }

function clearPings() {
  // Servers with pings, then the channels and threads in them that have pings.
  var servers = lc.guilds().filter(function (g) { return g.mentions > 0; });
  if (servers.length === 0) {
    lc.toast('No server pings.');
    return;
  }
  var ids = [];
  var pings = 0;
  servers.forEach(function (g) {
    lc.channels(g.id).forEach(function (ch) {
      if (ch.mentions > 0) {
        ids.push(ch.id);
        pings += ch.mentions;
      }
    });
  });
  if (ids.length === 0) {
    lc.toast('No server pings.');
    return;
  }
  // One request per 100 channels, like Discord's own "mark as read".
  lc.markChannelsRead(ids);
  lc.toast('Cleared ' + plural(pings, 'ping', 'pings') + ' in ' + plural(servers.length, 'server', 'servers') + '.');
}

lc.addButton({ id: 'clear-pings', slot: 'home', label: 'Clear pings', icon: 'bell', onClick: clearPings });
lc.addButton({ id: 'clear-pings-chat', slot: 'chat', label: 'Clear all pings', icon: 'bell', onClick: clearPings });
