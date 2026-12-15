#!/bin/sh
# Builds the referee module for the game server:
# target/wasm32-unknown-unknown/release/bestiarium_referee.wasm
set -eu
cd "$(dirname "$0")/../.."
cargo build --package bestiarium-referee --target wasm32-unknown-unknown --release
