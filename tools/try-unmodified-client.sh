#!/bin/sh
# Checks that a client with no mods can join a server running the mod, and use a lock.
#
# Starts a dedicated server with the mod (in mod/run-server), then a client that has no mods
# at all (the plainclient project), which joins by itself. Everything is then driven from the
# server's remote console: open a terminal for the player, answer it as the player would, and
# see whether the lock opened and the player is still connected.
#
# With --pack the server also offers the mod's resource pack (served from this machine), the
# client is set to accept it, and the check is that the server sees the pack loaded: that
# player is then sent the computer and items in the form the pack draws properly.
#
# A Minecraft window opens for a minute or two and closes by itself.
set -u
PACK=no
[ "${1:-}" = "--pack" ] && PACK=yes
cd "$(dirname "$0")/.."
: "${JAVA_HOME:=/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home}"
export JAVA_HOME

RUN=mod/run-server
PORT=25566
RCON_PORT=25576
PACK_PORT=25586
RCON_PASSWORD=$(od -An -N8 -tx1 /dev/urandom | tr -d ' \n')
SERVER_LOG=build/try-server.log
CLIENT_LOG=build/try-client.log
mkdir -p "$RUN" build

# The Minecraft EULA has to be accepted for a dedicated server to start. The project owner
# agreed to this for local test servers.
echo "eula=true" > "$RUN/eula.txt"
rm -rf "$RUN/world"
cat > "$RUN/server.properties" <<PROPS
online-mode=false
white-list=false
enforce-secure-profile=false
server-port=$PORT
enable-rcon=true
rcon.port=$RCON_PORT
rcon.password=$RCON_PASSWORD
broadcast-rcon-to-ops=false
level-type=minecraft\:flat
generate-structures=false
spawn-protection=0
gamemode=creative
motd=minecorruption unmodified-client test
PROPS

if [ "$PACK" = yes ]; then
    ./gradlew :mod:resourcePack -q > /dev/null || { echo "FAIL: could not build the resource pack"; exit 1; }
    ZIP=mod/build/libs/minecorruption-resource-pack.zip
    cat >> "$RUN/server.properties" <<PROPS
resource-pack=http\://127.0.0.1\:$PACK_PORT/minecorruption-resource-pack.zip
resource-pack-sha1=$(shasum -a 1 "$ZIP" | cut -d' ' -f1)
require-resource-pack=true
PROPS
    python3 -m http.server "$PACK_PORT" --bind 127.0.0.1 --directory mod/build/libs > build/try-pack-http.log 2>&1 &
    PACK_SERVER=$!
fi

rcon() { python3 tools/rcon.py "$RCON_PORT" "$RCON_PASSWORD" "$@"; }
wait_for() {    # wait_for FILE PATTERN SECONDS
    i=0
    while [ "$i" -lt "$3" ]; do
        grep -q "$2" "$1" 2>/dev/null && return 0
        sleep 2; i=$((i + 2))
    done
    return 1
}
finish() {
    pkill -f quickPlayMultiplayer 2>/dev/null
    [ -n "${PACK_SERVER:-}" ] && kill "$PACK_SERVER" 2>/dev/null
    rcon stop >/dev/null 2>&1
    sleep 5
    pkill -f "run-server" 2>/dev/null
    exit "$1"
}

echo "starting the server..."
./gradlew :mod:runServer --args=nogui --console=plain > "$SERVER_LOG" 2>&1 &
wait_for "$SERVER_LOG" 'Done (' 240 || { echo "FAIL: the server did not start; see $SERVER_LOG"; finish 1; }
wait_for "$SERVER_LOG" 'RCON running' 30

rcon "forceload add -16 -16 15 15" "setworldspawn 0 -60 0" \
     "setblock 0 -60 3 minecorruption:computer[facing=north]" "setblock 0 -60 4 minecraft:redstone_lamp" \
     "setblock 2 -60 3 minecorruption:plot_stake" "minecorruption flash 0 -60 3 minecorruption:door"

# A fresh game folder opens on a welcome screen, and warns before the first multiplayer join;
# either would leave the client sitting there. Say both have been seen.
CLIENT_RUN=plainclient/run
mkdir -p "$CLIENT_RUN"
touch "$CLIENT_RUN/options.txt"
grep -vE "^(onboardAccessibility|skipMultiplayerWarning|tutorialStep):" "$CLIENT_RUN/options.txt" > "$CLIENT_RUN/options.new"
printf 'onboardAccessibility:false\nskipMultiplayerWarning:true\ntutorialStep:none\n' >> "$CLIENT_RUN/options.new"
mv "$CLIENT_RUN/options.new" "$CLIENT_RUN/options.txt"

# A client asks before taking a server's resource pack, unless its server list says this
# server's packs are always accepted. Write a server list that says so (or, without --pack, none).
rm -f "$CLIENT_RUN/servers.dat"
[ "$PACK" = yes ] && python3 - "$CLIENT_RUN/servers.dat" "localhost:$PORT" <<'PY'
import struct, sys
def name(s): b = s.encode(); return struct.pack(">H", len(b)) + b
def string(key, value): return b"\x08" + name(key) + name(value)
entry = string("ip", sys.argv[2]) + string("name", "test server") + b"\x01" + name("acceptTextures") + b"\x01" + b"\x00"
body = b"\x09" + name("servers") + b"\x0a" + struct.pack(">i", 1) + entry + b"\x00"
open(sys.argv[1], "wb").write(b"\x0a" + name("") + body)
PY

echo "starting a client with no mods..."
./gradlew :plainclient:runClient -PtestServerPort=$PORT --console=plain > "$CLIENT_LOG" 2>&1 &
wait_for "$SERVER_LOG" 'joined the game' 300 || { echo "FAIL: the client never joined"; grep -iE "disconnect|lost connection|exception" "$SERVER_LOG" "$CLIENT_LOG" | tail -15; finish 1; }
echo "the client joined."
sleep 12        # let it receive the chunks with our blocks in them

rcon "tp @a 0.5 -60 0.5 0 10" "give @a minecorruption:debugger" "give @a minecorruption:computer" "give @a minecorruption:plot_stake"
sleep 4
echo "players after receiving the blocks and items: $(rcon list)"

rcon "minecorruption open 0 -60 3 @a"
sleep 4
screencapture -x build/try-unmodified-terminal.png 2>/dev/null
rcon "execute as @a run mcterm letmein"
sleep 3
WRONG=$(rcon "execute if block 0 -60 3 minecorruption:computer[powered=true]")
rcon "execute as @a run mcterm hunter2"
sleep 4
RIGHT=$(rcon "execute if block 0 -60 3 minecorruption:computer[powered=true]")
screencapture -x build/try-unmodified-granted.png 2>/dev/null
rcon "execute as @a run mcclose"
sleep 3
PLAYERS=$(rcon list)
PACKED=$(rcon "minecorruption pack")

echo "after a wrong password:  ${WRONG:-(no reply)}"
echo "after the right one:     ${RIGHT:-(no reply)}"
echo "players at the end:      $PLAYERS"
echo "--- anything alarming in the client's log:"
grep -iE "exception|disconnect|kicked|invalid|unknown (block|item|registry)|failed to (decode|handle)|Error" "$CLIENT_LOG" \
    | grep -viE "SignedJWT|HttpException|Realms|signaling|mvk-|profile|Narrator" | head -20
echo "--- and in the server's:"
grep -iE "lost connection|exception|kicked" "$SERVER_LOG" | head -10

case "$RIGHT" in *"Test passed"*) ;; *) echo "FAIL: the lock did not open"; finish 1;; esac
case "$WRONG" in *"Test passed"*) echo "FAIL: the lock opened for a wrong password"; finish 1;; esac
case "$PLAYERS" in *"There are 1 of"*) ;; *) echo "FAIL: the client is no longer connected"; finish 1;; esac
if [ "$PACK" = yes ]; then
    echo "the pack:                $(echo "$PACKED" | tail -1)"
    echo "--- what the client's log says about resource packs and models:"
    grep -iE "resource ?pack|Unable to load model|Missing model|blockstate|note_block" "$CLIENT_LOG" | head -12
    case "$PACKED" in *"1 player(s) online have loaded it"*) ;; *) echo "FAIL: the server did not see the client load the resource pack"; finish 1;; esac
    echo "PASS: a client with no mods joined, took the resource pack, and opened the lock."
    finish 0
fi
echo "PASS: a client with no mods joined, saw the blocks, and opened the lock through the dialog commands."
finish 0
