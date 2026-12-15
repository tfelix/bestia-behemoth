#!/bin/sh
# Builds the table module for the game server:
# target/wasm32-unknown-unknown/release/bestiarium_table.wasm
set -eu
cd "$(dirname "$0")/../.."
cargo build --package bestiarium-table --target wasm32-unknown-unknown --release
