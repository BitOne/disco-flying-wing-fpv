# The PC as the Disco's Wi-Fi for a real SkyController 2: hostapd and dnsmasq
# on an access point interface next to the PC's own Wi-Fi connection, and a
# scan reading a real Disco's beacon, and a capture of the access point's
# traffic. Run with --network host --cap-add NET_ADMIN.
#
# hostapd is Debian's, rebuilt from its source with one change: it sets the
# spectrum management (802.11h) capability on 2.4 GHz too, when
# spectrum_mgmt_required is set, as the real Disco does (NOTES.md section 48).
FROM debian:bookworm-slim AS hostapd

ARG DEBIAN_FRONTEND=noninteractive
RUN sed -i 's/^Types: deb$/Types: deb deb-src/' /etc/apt/sources.list.d/debian.sources \
    && apt-get update && apt-get install -y --no-install-recommends \
        dpkg-dev build-essential pkg-config libnl-3-dev libnl-genl-3-dev \
        libnl-route-3-dev libssl-dev \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src
RUN apt-get update && apt-get source wpa && rm -rf /var/lib/apt/lists/*
RUN cd wpa-2.10 \
    && grep -q 'mode == HOSTAPD_MODE_IEEE80211A &&$' src/ap/ieee802_11.c \
    && sed -i '/hapd->iface->current_mode->mode == HOSTAPD_MODE_IEEE80211A &&$/{N;s/hapd->iface->current_mode->mode == HOSTAPD_MODE_IEEE80211A &&\n\t    (hapd->iconf->spectrum_mgmt_required || dfs))/(hapd->iconf->spectrum_mgmt_required || dfs))/}' src/ap/ieee802_11.c \
    && ! grep -q 'mode == HOSTAPD_MODE_IEEE80211A &&$' src/ap/ieee802_11.c \
    && cp debian/config/hostapd/linux hostapd/.config \
    && make -C hostapd -j"$(nproc)" hostapd

FROM debian:bookworm-slim

ARG DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
        hostapd dnsmasq-base iw iproute2 procps gawk tcpdump \
    && rm -rf /var/lib/apt/lists/*
COPY --from=hostapd /src/wpa-2.10/hostapd/hostapd /usr/sbin/hostapd

COPY wifi-ap.sh /usr/local/bin/wifi-ap
RUN chmod a+rx /usr/local/bin/wifi-ap
ENTRYPOINT ["/usr/local/bin/wifi-ap"]
