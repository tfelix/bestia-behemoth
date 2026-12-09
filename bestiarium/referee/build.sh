#!/bin/sh
# Builds the referee module for the game server: referee/bestiarium_referee.wasm
set -eu
cd "$(dirname "$0")/.."
cargo build --package bestiarium-referee --target wasm32-unknown-unknown --release
cp target/wasm32-unknown-unknown/release/bestiarium_referee.wasm referee/
