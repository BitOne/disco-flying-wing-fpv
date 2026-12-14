# OpenStreetMap extract

`maisonnay.json` holds what the Gazebo world takes from the plain around
the TDF radio mast of Maisonnay (Deux-Sevres, France), in a 7 km square
centred on the take-off field (46.19976, -0.05614): roads and tracks,
buildings of 40 m² or more, woods, meadows, farmland, villages, water,
hedges and the mast. `rig/sim/bridge/src/osm-fetch.ts` downloads it from
the Overpass API:

    node src/osm-fetch.ts ../gazebo/osm/maisonnay.json 46.19976 -0.05614 3500

Map data (c) OpenStreetMap contributors, under the Open Database License
1.0 (https://www.openstreetmap.org/copyright). This file is a derived
database: it is under the same licence.
