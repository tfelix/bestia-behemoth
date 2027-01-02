---
name: asset-library
description: Where the ready-made art packs are on disk (the bestia-assets repo next to this one, folder third_party), how to take a file from one into the Godot client, and how to add a new pack. Read this BEFORE searching the web for an asset, downloading a pack, or drawing or generating a UI graphic, texture, particle, prop or animation, because a fitting pack may already be there. Triggers on: Kenney, KayKit, Quaternius, itch.io, asset pack, third_party, bestia-assets, free asset, CC0, input prompt, key icon, cursor, border, frame, pattern, splat, decal, foliage, billboard, particle texture, prototype texture, placeholder.
---

# Asset Library

Downloaded packs live unchanged in `bestia-assets`, the repo next to this one. They are in **no** repo, Git ignores them
there, so they exist only on this machine. `third_party/README.md` is the exception: it lists every pack with content, use, licence and source. **Read that file first**, this skill
does not repeat the list. The path also works from a worktree:

```bash
P="$(git rev-parse --path-format=absolute --git-common-dir)/../../bestia-assets/third_party"
ls "$P"; cat "$P/README.md"
```

If a folder has no entry in the README, read its licence file and add the entry. Most packs have a preview image in
their folder, look at it before you pick a file.

## Taking a file into the client

1. Copy only the files you need, next to the scene or theme that uses them. Never link to `bestia-assets`.
2. Let Godot import them and commit the `.import` file with each one.
3. Add the pack to `clients/godot/src/CREDITS.txt`, one block per pack (skill `attribution`).
4. Write in the pack's entry in `third_party/README.md` which client file came from which pack file, and what you
   changed.

## Adding a pack

1. The licence must allow redistribution, because the game ships the files. Prefer CC0. Check the page **and** the
   licence file in the download.
2. A download needs the user's OK: name the file, its source and its size.
3. itch.io: open `<pack url>/purchase` in the in-app browser, then "No thanks, just take me to the downloads", then
   "Download". The user gets a save dialog, so do not click twice. Never pay, log in or enter an email address.
4. Unpack into `third_party/<author>_<pack>_<version>/`, unchanged and with its licence file. Leave the version out if
   the licence file names none.
5. Add a table row and an entry to `third_party/README.md` and commit only that. This skill needs no change.

Models and icons made for this game are not packs. They have their own folders, see the README of `bestia-assets`.
