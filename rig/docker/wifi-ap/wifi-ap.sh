#!/usr/bin/env bash
# The Disco's Wi-Fi, played by the PC, for a real SkyController 2 (NOTES.md
# section 43).
#
# usage: wifi-ap scan
#        wifi-ap iface
#        wifi-ap ap
#
# scan: lists the Parrot devices in range from their beacons (vendor element,
# OUI 90:03:b7: the model id, then the serial number, then a 0 byte), and
# prints the first Disco as DISCO_SSID, DISCO_SERIAL, DISCO_BSSID,
# DISCO_SECURITY lines.
#
# iface: adds the access point interface (AP_IFACE) next to WIFI_IFACE, with
# DISCO_BSSID as its address if given. Run before ap so NetworkManager can be
# told to leave it alone (it hands new interfaces to wpa_supplicant, and
# hostapd then cannot set the access point mode).
#
# ap: the access point on AP_IFACE (added if missing), next to WIFI_IFACE, on its
# channel when it is connected (the card allows one channel for both), with
# the Disco's address 192.168.42.1, its SSID, its BSSID if given, and its
# beacon element with DISCO_SERIAL, so the controller takes it for the Disco
# it knows. Open, or WPA2 with DISCO_KEY. dnsmasq gives addresses from
# 192.168.42.10 (the controller sets 192.168.42.3 itself). Stopped by
# SIGTERM: the interface is removed.
set -euo pipefail

WIFI_IFACE=${WIFI_IFACE:-}
AP_IFACE=${AP_IFACE:-discoap}
AP_ADDR=192.168.42.1
PARROT_OUI=9003b7
DISCO_MODEL=090e
RUN_DIR=/run/wifi-ap

# Prints the first managed Wi-Fi interface when WIFI_IFACE is empty.
wifi_iface() {
	if [ -n "$WIFI_IFACE" ]; then
		echo "$WIFI_IFACE"
		return
	fi
	iw dev | awk -v ap="$AP_IFACE" '/Interface/ { i = $2 } /type managed/ && i != ap { print i; exit }'
}

# Scans with the managed interface, retrying while the card is busy.
scan() {
	local iface tries=0
	iface=$(wifi_iface)
	[ -n "$iface" ] || { echo "no managed Wi-Fi interface" >&2; exit 1; }
	until iw dev "$iface" scan 2>/tmp/scan.err; do
		tries=$((tries + 1))
		[ $tries -lt 5 ] || { cat /tmp/scan.err >&2; exit 1; }
		sleep 2
	done | gawk -v oui="$PARROT_OUI" -v disco="$DISCO_MODEL" '
		function flush() {
			if (serial != "") {
				printf "found %s model %s serial %s ssid \"%s\" freq %s %s\n", \
					bssid, model, serial, ssid, freq, sec > "/dev/stderr"
				if (model == disco && !done) {
					printf "DISCO_SSID=%s\nDISCO_SERIAL=%s\nDISCO_BSSID=%s\nDISCO_SECURITY=%s\n", \
						ssid, serial, bssid, sec
					done = 1
				}
			}
			serial = ""; model = ""; ssid = ""; freq = ""; sec = "open"
		}
		/^BSS / { flush(); bssid = substr($2, 1, 17) }
		/^\tfreq:/ { freq = $2 }
		/^\tSSID:/ { ssid = substr($0, index($0, ":") + 2) }
		/^\tRSN:/ { sec = "wpa2" }
		/Vendor specific: OUI/ {
			o = $4; gsub(/[:,]/, "", o)
			if (o != oui) next
			hex = ""
			for (i = 6; i <= NF; i++) hex = hex $i
			model = substr(hex, 1, 4)
			serial = ""
			for (i = 5; i + 1 <= length(hex); i += 2) {
				c = strtonum("0x" substr(hex, i, 2))
				if (c == 0) break
				serial = serial sprintf("%c", c)
			}
		}
		END { flush(); if (!done) { print "no Disco in range" > "/dev/stderr"; exit 2 } }
	'
}

# Prints the channel number of a frequency in MHz.
channel_of() {
	local f=$1
	if [ "$f" -eq 2484 ]; then echo 14
	elif [ "$f" -lt 3000 ]; then echo $(( (f - 2407) / 5 ))
	else echo $(( (f - 5000) / 5 ))
	fi
}

BROADCOM_ELEMENT=dd090010180202004c0000
DISCO_11H_ELEMENTS=${DISCO_11H_ELEMENTS-23021100200100}

# Prints the vendor element of the Disco's beacon for a serial number.
beacon_element() {
	local data
	data=${PARROT_OUI}${DISCO_MODEL}$(printf '%s' "$1" | od -An -tx1 | tr -d ' \n')00
	printf 'dd%02x%s' $(( ${#data} / 2 )) "$data"
}

# Adds the access point interface on the Wi-Fi card's phy, with the Disco's
# BSSID or a Parrot-like address.
make_iface() {
	local iface phy
	iface=$(wifi_iface)
	[ -n "$iface" ] || { echo "no managed Wi-Fi interface" >&2; exit 1; }
	phy=phy$(iw dev "$iface" info | awk '/wiphy/ { print $2 }')
	iw dev "$AP_IFACE" del 2>/dev/null || true
	iw phy "$phy" interface add "$AP_IFACE" type __ap
	ip link set "$AP_IFACE" address "${DISCO_BSSID:-$(printf 'a0:14:3d:%02x:%02x:%02x' $((RANDOM % 256)) $((RANDOM % 256)) $((RANDOM % 256)))}"
	echo "interface $AP_IFACE added on $phy"
}

# Removes the access point interface and stops dnsmasq.
cleanup() {
	[ -f $RUN_DIR/dnsmasq.pid ] && kill "$(cat $RUN_DIR/dnsmasq.pid)" 2>/dev/null || true
	pkill hostapd 2>/dev/null || true
	iw dev "$AP_IFACE" del 2>/dev/null || true
	echo "access point $AP_IFACE removed"
}

# Starts the access point and runs hostapd until stopped, with its debug
# log. For tests, the env file can set DISCO_COUNTRY (a country element),
# AP_HT=0 (no 802.11n and WMM), AP_BEACON_INT (ms), AP_PROBE_RESP=0
# (beacons only) and AP_RATES=ofdm (6 Mbps and up, 6 Mbps basic).
# AP_LIKE_DISCO=1 copies the real Disco's beacon (NOTES.md section 48):
# 802.11h spectrum management with a power constraint and a TPC report
# (hostapd adds these on 5 GHz only), country FR unless
# DISCO_COUNTRY says otherwise, 6 Mbps as the only legacy rate, and
# Broadcom's vendor element.
ap() {
	local iface freq channel hw_mode
	: "${DISCO_SSID:?DISCO_SSID missing (make disco-scan)}"
	: "${DISCO_SERIAL:?DISCO_SERIAL missing (make disco-scan)}"
	iface=$(wifi_iface)
	[ -n "$iface" ] || { echo "no managed Wi-Fi interface" >&2; exit 1; }
	channel=${CHANNEL:-}
	if [ -z "$channel" ]; then
		freq=$(iw dev "$iface" link | awk '/freq:/ { printf "%d", $2 }')
		channel=$(channel_of "${freq:-2437}")
	fi
	if [ "$channel" -le 14 ]; then hw_mode=g; else hw_mode=a; fi
	mkdir -p $RUN_DIR
	iw dev "$AP_IFACE" info >/dev/null 2>&1 || make_iface
	trap cleanup EXIT
	trap 'exit 0' TERM INT
	ip addr flush dev "$AP_IFACE"
	ip addr add $AP_ADDR/24 dev "$AP_IFACE"
	{
		echo "interface=$AP_IFACE"
		echo "driver=nl80211"
		echo "ssid=$DISCO_SSID"
		echo "hw_mode=$hw_mode"
		echo "channel=$channel"
		echo "ieee80211n=${AP_HT:-1}"
		echo "wmm_enabled=${AP_HT:-1}"
		echo "auth_algs=1"
		echo "beacon_int=${AP_BEACON_INT:-100}"
		echo "send_probe_response=${AP_PROBE_RESP:-1}"
		if [ "${AP_LIKE_DISCO:-}" = 1 ]; then
			echo "supported_rates=60"
			echo "basic_rates=60"
			echo "country_code=${DISCO_COUNTRY:-FR}"
			echo "ieee80211d=1"
			echo "ieee80211h=1"
			echo "spectrum_mgmt_required=1"
			echo "local_pwr_constraint=0"
		elif [ "${AP_RATES:-}" = ofdm ]; then
			echo "supported_rates=60 90 120 180 240 360 480 540"
			echo "basic_rates=60"
		fi
		if [ -n "${DISCO_COUNTRY:-}" ] && [ "${AP_LIKE_DISCO:-}" != 1 ]; then
			echo "country_code=$DISCO_COUNTRY"
			echo "ieee80211d=1"
		fi
		echo "vendor_elements=$(beacon_element "$DISCO_SERIAL")${AP_LIKE_DISCO:+$DISCO_11H_ELEMENTS$BROADCOM_ELEMENT}"
		if [ -n "${DISCO_KEY:-}" ]; then
			echo "wpa=2"
			echo "wpa_key_mgmt=WPA-PSK"
			echo "rsn_pairwise=CCMP"
			echo "wpa_passphrase=$DISCO_KEY"
		fi
	} > $RUN_DIR/hostapd.conf
	echo "access point $AP_IFACE, channel $channel: ssid \"$DISCO_SSID\", serial $DISCO_SERIAL, ${DISCO_BSSID:-own address}, ${DISCO_KEY:+wpa2}${DISCO_KEY:-open}"
	hostapd -d $RUN_DIR/hostapd.conf &
	local hostapd_pid=$!
	for _ in $(seq 1 20); do
		ip link show "$AP_IFACE" | grep -q "state UP" && break
		sleep 0.5
	done
	dnsmasq --interface="$AP_IFACE" --bind-interfaces --except-interface=lo --port=0 \
		--dhcp-range=192.168.42.10,192.168.42.50,12h --dhcp-option=3 --dhcp-option=6 \
		--pid-file=$RUN_DIR/dnsmasq.pid --log-dhcp --log-facility=-
	wait $hostapd_pid
}

# Captures the access point's traffic into $CAPTURE_FILE, packets cut at 256
# bytes: whole ARSDK commands, only the headers of the video. The file goes
# to $OWNER (uid:gid) when the capture stops.
capture() {
	local pid
	tcpdump -i "$AP_IFACE" -Z root -s 256 -U -w "$CAPTURE_FILE" &
	pid=$!
	trap 'kill "$pid" 2>/dev/null' TERM INT
	wait "$pid" || true
	wait "$pid" 2>/dev/null || true
	[ -z "${OWNER:-}" ] || chown "$OWNER" "$CAPTURE_FILE"
}

case "${1:-}" in
	scan) scan ;;
	iface) make_iface ;;
	ap) ap ;;
	capture) capture ;;
	*) echo "usage: wifi-ap scan | iface | ap | capture" >&2; exit 1 ;;
esac
