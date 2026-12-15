using System;
using System.Collections.Generic;
using System.IO;
using BestiaBehemothClient.Game.World;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Map
{
  /// <summary>
  /// The voxels that changed in one chunk, rather than the chunk that contains them.
  /// </summary>
  /// <remarks>
  /// A swing's worth of mining is a few hundred bytes against three kilobytes for the chunk, which is
  /// what makes a crowded dig affordable: thirty players in range cost thirty copies of the patch, not thirty
  /// copies of the chunk.
  ///
  /// <para>
  /// <see cref="FromRevision"/> is an assertion rather than a mechanism - one connection is one ordered
  /// stream, and the server always sends a snapshot before any patch built on it. If it does not match what
  /// is held, something has gone wrong and the right response is to discard the chunk and ask for it again,
  /// never to apply the edits to the wrong base.
  /// </para>
  ///
  /// <para>
  /// <see cref="Encoding"/> is checked and not merely carried, and it is the only thing standing between a
  /// version skew and silent corruption. Every byte of a packed edit stream is a legal varint
  /// continuation, so a decoder reading the wrong format does not fail - it produces plausible geometry. The
  /// revision check cannot catch that, because the revision really did advance, and <c>base_hash</c> is only
  /// carried on a snapshot and never re-verified on a patch.
  /// </para>
  /// </remarks>
  [GlobalClass]
  public partial class ChunkPatchSMSG : MapSMSG
  {
    public ChunkKey Key { get; private init; }

    [Export] public uint FromRevision { get; set; }
    [Export] public uint ToRevision { get; set; }

    /// <summary>How many voxels this patch describes, as the server counted them.</summary>
    /// <remarks>
    /// Carried rather than derived from <see cref="Edits"/>'s length: indices are delta coded, so there is no
    /// division that recovers it.
    /// </remarks>
    [Export] public uint EditCount { get; set; }

    public global::Protocol.ChunkPatchEncoding Encoding { get; private init; }

    public byte[] Edits { get; private init; } = Array.Empty<byte>();

    public static ChunkPatchSMSG FromProto(global::Protocol.ChunkPatchSMSG proto)
    {
      return new ChunkPatchSMSG
      {
        Key = ChunkKey.FromProto(proto.Pos),
        FromRevision = proto.FromRevision,
        ToRevision = proto.ToRevision,
        EditCount = proto.EditCount,
        Encoding = proto.Encoding,
        Edits = proto.Edits.ToByteArray()
      };
    }

    /// <summary>
    /// The edits, or a throw if this build does not know the format they are in.
    /// </summary>
    /// <exception cref="InvalidDataException">
    /// The patch names an encoding this build cannot read. Refusing is the whole reason the field exists -
    /// guessing would decode to plausible garbage and put this client quietly out of step with the server.
    /// </exception>
    public List<ChunkEditCodec.Edit> Decode()
    {
      if (Encoding != global::Protocol.ChunkPatchEncoding.EditV1)
      {
        throw new InvalidDataException(
          $"Chunk patch for {Key} is encoded as {Encoding}, which this build cannot read");
      }

      return ChunkEditCodec.Decode(Edits);
    }

    public override string ToString() =>
      $"ChunkPatch[{Key} rev {FromRevision}->{ToRevision}, {EditCount} edits, {Edits.Length} B]";
  }
}
