---
name: gen-protobuf
description: Regenerate the C# protobuf client files after editing any .proto file in libs/protocol/src/main/proto/. Use this whenever a .proto message definition changed, before committing — otherwise the Godot client (clients/godot) keeps stale generated code that no longer matches the schema. Triggers on: .proto, protobuf, protoc, Envelope, CMSG, SMSG, libs/protocol, regenerate proto, gen-protobuf, genCSharp.
---

# Regenerate Protobuf Messages

Run this after modifying any `.proto` file in `libs/protocol/src/main/proto/` to regenerate the C# files used by
the Godot client.

## How to run

```
./gradlew :protocol:genCSharp
```

The same command works on every platform. Gradle fetches `protoc` at the version pinned in
`gradle/libs.versions.toml` (`protobuf`), the same compiler that generates the servers' Java classes, so both sides
always come from one compiler. Nothing is vendored and nothing has to be on `PATH`.

## What it does

- `generateProto` compiles every `.proto` under `libs/protocol/src/main/proto/` to Java and C#.
- `genCSharp` syncs the C# into `clients/godot/src/Protocol/`: changed files are rewritten, and the C# of a deleted
  `.proto` is removed. The untracked `.cs.uid` files Godot writes beside them are kept.

## Important notes

- **A brand-new `.proto` needs no build change.** The plugin compiles the whole source set.
- **Comment-only `.proto` edits still need a run.** protoc copies a field's leading comment into the generated
  `/// <summary>`.
- The C# output files are committed to the repo. Always regenerate and commit them together with the `.proto`
  change. CI's client job runs `genCSharp` and fails if `clients/godot/src/Protocol/` differs from what is committed.
- The Kotlin/JVM classes (package `net.bestia.protocol`) are generated at build time, so they need no manual step.
- After regenerating, verify the expected types exist in the output (e.g. `grep COMMAND clients/godot/src/Protocol/ChatCmsg.cs`).
