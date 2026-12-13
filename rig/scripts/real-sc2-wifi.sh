#!/usr/bin/env bash
# The PC's Wi-Fi as the Disco's, for a real SkyController 2 (NOTES.md
# section 43).
#
# usage: real-sc2-wifi.sh start <image> <container> <ap-iface> <real-disco.env> <state-file>
#        real-sc2-wifi.sh stop  <container> <state-file>
#
# start: the card runs its access point on the channel of its own connection
# (one channel for both), and refuses one on 5 GHz here ("No IR"): a
# connection on 5 GHz is moved to 2.4 GHz (its band set to bg, the previous
# band saved in the state file), then the access point interface is added,
# NetworkManager told to leave it alone, and the access point started
# (rig/docker/wifi-ap). WIFI_IFACE picks the card, DISCO_KEY sets WPA2.
#
# stop: stops the access point (its interface is removed) and gives the
# connection its band back.
set -euo pipefail

# Prints the connected Wi-Fi interface, or WIFI_IFACE.
wifi_iface() {
	if [ -n "${WIFI_IFACE:-}" ]; then
		echo "$WIFI_IFACE"
		return
	fi
	nmcli -t -f DEVICE,TYPE,STATE device | awk -F: '$2 == "wifi" && $3 == "connected" { print $1; exit }'
}

# Prints the frequency in MHz the interface is connected on, empty if none.
wifi_freq() {
	iw dev "$1" link 2>/dev/null | awk '/freq:/ { printf "%d", $2 }'
}

# Moves the interface's connection to 2.4 GHz if it is on 5 GHz.
move_to_2ghz() {
	local iface=$1 state=$2 conn band freq
	freq=$(wifi_freq "$iface")
	[ -n "$freq" ] && [ "$freq" -ge 3000 ] || return 0
	conn=$(nmcli -t -f NAME,DEVICE connection show --active | awk -F: -v d="$iface" '$2 == d { print $1; exit }')
	[ -n "$conn" ] || return 0
	band=$(nmcli -g 802-11-wireless.band connection show "$conn")
	[ -s "$state" ] || printf '%s\n%s\n' "$conn" "$band" > "$state"
	echo "moving \"$conn\" to 2.4 GHz for the access point (back with make real-sc2-stop)"
	nmcli connection modify "$conn" 802-11-wireless.band bg
	nmcli connection up "$conn" >/dev/null
	freq=$(wifi_freq "$iface")
	if [ -z "$freq" ] || [ "$freq" -ge 3000 ]; then
		echo "\"$conn\" has no 2.4 GHz access point in range: no access point possible next to it" >&2
		return 1
	fi
}

# Gives the connection saved in the state file its band back.
restore_band() {
	local state=$1 conn band
	[ -s "$state" ] || return 0
	conn=$(sed -n 1p "$state")
	band=$(sed -n 2p "$state")
	nmcli connection modify "$conn" 802-11-wireless.band "$band"
	nmcli connection up "$conn" >/dev/null || true
	: > "$state"
	echo "\"$conn\" back to its band (${band:-automatic})"
}

# Starts the access point.
start() {
	local image=$1 name=$2 ap=$3 env=$4 state=$5 iface run
	iface=$(wifi_iface)
	[ -n "$iface" ] || { echo "no Wi-Fi interface (WIFI_IFACE)" >&2; exit 1; }
	move_to_2ghz "$iface" "$state" || { restore_band "$state"; exit 1; }
	run=(docker run --network host --cap-add NET_ADMIN --cap-add NET_RAW
		-e WIFI_IFACE="$iface" -e AP_IFACE="$ap" --env-file "$env")
	"${run[@]}" --rm "$image" iface
	for _ in $(seq 1 20); do
		nmcli -t -f DEVICE device | grep -qx "$ap" && break
		sleep 0.25
	done
	nmcli device set "$ap" managed no || true
	sleep 2
	"${run[@]}" -d --name "$name" -e DISCO_KEY="${DISCO_KEY:-}" "$image" ap >/dev/null
	for _ in $(seq 1 20); do
		ip -br addr show "$ap" 2>/dev/null | grep -q 192.168.42.1 && break
		sleep 0.5
	done
	sleep 2
	if ! docker logs "$name" 2>&1 | grep AP-ENABLED >/dev/null; then
		docker logs "$name" >&2 || true
		stop "$name" "$state"
		exit 1
	fi
	docker logs "$name" 2>&1 | grep "^access point"
}

# Stops the access point and restores the band.
stop() {
	local name=$1 state=$2
	docker stop -t 5 "$name" >/dev/null 2>&1 || true
	docker rm -f "$name" >/dev/null 2>&1 || true
	restore_band "$state"
}

case "${1:-}" in
	start) shift; start "$@" ;;
	stop) shift; stop "$@" ;;
	*) echo "usage: real-sc2-wifi.sh start|stop ..." >&2; exit 1 ;;
esac
