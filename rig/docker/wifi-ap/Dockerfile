# The PC as the Disco's Wi-Fi for a real SkyController 2: hostapd and dnsmasq
# on an access point interface next to the PC's own Wi-Fi connection, and a
# scan reading a real Disco's beacon, and a capture of the access point's
# traffic. Run with --network host --cap-add NET_ADMIN.
FROM debian:bookworm-slim

ARG DEBIAN_FRONTEND=noninteractive
RUN apt-get update && apt-get install -y --no-install-recommends \
        hostapd dnsmasq-base iw iproute2 procps gawk tcpdump \
    && rm -rf /var/lib/apt/lists/*

COPY wifi-ap.sh /usr/local/bin/wifi-ap
RUN chmod a+rx /usr/local/bin/wifi-ap
ENTRYPOINT ["/usr/local/bin/wifi-ap"]
