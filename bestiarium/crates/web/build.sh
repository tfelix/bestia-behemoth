#!/bin/sh
# Builds the WebAssembly module and puts it next to the page.
set -eu
cd "$(dirname "$0")/../.."
cargo build --package bestiarium-web --target wasm32-unknown-unknown --release
cp target/wasm32-unknown-unknown/release/bestiarium_web.wasm crates/web/www/
