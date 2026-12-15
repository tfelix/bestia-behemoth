using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using Protocol;
using Entry = Protocol.ChunkStaticEntitiesSMSG.Types.Entry;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The home the player wakes up in: a 12 × 8 room of wooden walls under a flat roof on an earth floor, with a chest,
  /// a desk and a door to the south that stays shut until the player is ready to go out.
  /// </summary>
  /// <remarks>
  /// Built from the pieces a player builds with, so the client draws them and walks against their walls by its own
  /// rules. Piece positions are their origin tile; a wall turned once runs east along the north side of its row. No
  /// floor pieces: items on the ground lie on the terrain, and a built floor half a voxel above it would hide them.
  /// The boards are drawn flat on the earth instead, by <c>intro_stage.gd</c>.
  /// </remarks>
  public static class IntroHouse
  {
    /// <summary>zone-server's <c>StaticEntityKind</c> ordinals.</summary>
    private const uint WallKind = 52;
    private const uint DoorwayKind = 114;
    private const uint RoofKind = 115;

    /// <summary>A wall's height in voxels: the roof lies on top of the walls.</summary>
    private const int WallHeight = 3;
    private const uint ChestKind = 58;

    /// <summary>A plain brown box with no click action: the nearest thing to a desk the client draws.</summary>
    private const uint DeskKind = 36;

    /// <summary>The room's floor, inside its walls.</summary>
    public static readonly TileRect Room = new(202, 198, 213, 205);

    /// <summary>The room and its walls: the ground the house stands on.</summary>
    public static readonly TileRect Footprint = new(Room.Left - 1, Room.Top - 1, Room.Right + 1, Room.Bottom + 1);

    /// <summary>Two tiles wide in the south wall: open on its west tile, framed on its east one.</summary>
    public const int DoorX = 206;

    public static readonly ChunkKey Column = new(6, 6, 0);

    public const ulong ChestId = IntroProps.FirstPropId + 1_000;

    /// <summary>The apple is an item lying on the floor, which is an entity rather than a prop.</summary>
    public const ulong AppleEntityId = 900_001;
    private const ulong DeskId = ChestId + 1;
    private const ulong FirstPieceId = ChestId + 100;
    public const ulong ClosedDoorId = FirstPieceId + 99;
    private const ulong OpenDoorId = ClosedDoorId + 1;

    // Everything the player needs stands in the room's northern half: the camera looks north, and the south wall
    // hides the four rows behind it.
    public static readonly (int X, int Y) ChestTile = (Room.Left + 1, Room.Top + 1);
    public static readonly (int X, int Y) DeskTile = (Room.Right - 2, Room.Top + 1);

    /// <summary>Where the apple lies: on the floor beside the desk, as items always lie on the ground.</summary>
    public static readonly (int X, int Y) AppleTile = (DeskTile.X - 2, DeskTile.Y);

    /// <summary>The bed would stand here: where the player wakes up.</summary>
    public static readonly (int X, int Y) WakeUpTile = (Room.Left + 5, Room.Top + 2);

    public static ChunkStructuresSMSG Structures(int groundZ, bool doorOpen)
    {
      var batch = new ChunkStructuresSMSG { Pos = PosOf(Column) };
      batch.Pieces.Add(Pieces(groundZ));
      batch.Pieces.Add(doorOpen ? OpenDoor(groundZ) : ClosedDoor(groundZ));
      return batch;
    }

    /// <summary>The closed door, a wall piece, makes way for a doorway.</summary>
    public static StructureDeltaSMSG DoorOpening(int groundZ)
    {
      var delta = new StructureDeltaSMSG { Pos = PosOf(Column) };
      delta.Removed.Add(ClosedDoorId);
      delta.Added.Add(OpenDoor(groundZ));
      return delta;
    }

    public static IEnumerable<Entry> Props(int groundZ)
    {
      yield return Prop(ChestId, ChestKind, ChestTile, groundZ, heightDm: 8, halfLengthDm: 0, halfWidthDm: 0);
      yield return Prop(DeskId, DeskKind, DeskTile, groundZ, heightDm: 8, halfLengthDm: 10, halfWidthDm: 5);
    }

    private static IEnumerable<StructurePiece> Pieces(int groundZ)
    {
      var id = FirstPieceId;

      for (var y = Room.Top; y <= Room.Bottom; y += 2)
      {
        yield return Piece(id++, WallKind, Room.Left - 1, y, groundZ, turns: 0);
        yield return Piece(id++, WallKind, Room.Right, y, groundZ, turns: 0);
      }

      for (var x = Room.Left; x <= Room.Right; x += 2)
      {
        yield return Piece(id++, WallKind, x, Room.Top, groundZ, turns: 1);
        if (x != DoorX)
        {
          yield return Piece(id++, WallKind, x, Room.Bottom + 1, groundZ, turns: 1);
        }
      }

      // Over the room only: the client cuts the roof away while the player stands under it, and draws it again from
      // the step out of the door.
      for (var y = Room.Top; y <= Room.Bottom; y += 2)
      for (var x = Room.Left; x <= Room.Right; x += 2)
      {
        yield return Piece(id++, RoofKind, x, y, groundZ + WallHeight, turns: 0);
      }
    }

    private static StructurePiece ClosedDoor(int groundZ) =>
      Piece(ClosedDoorId, WallKind, DoorX, Room.Bottom + 1, groundZ, turns: 1);

    private static StructurePiece OpenDoor(int groundZ) =>
      Piece(OpenDoorId, DoorwayKind, DoorX, Room.Bottom + 1, groundZ, turns: 1);

    /// <summary>A piece's bottom sits in the first air voxel above the ground.</summary>
    private static StructurePiece Piece(ulong id, uint kind, int x, int y, int groundZ, uint turns) => new()
    {
      PieceId = id,
      Kind = kind,
      LocalX = (uint)(x - Column.X * WorldLayout.ChunkSize),
      LocalY = (uint)(y - Column.Y * WorldLayout.ChunkSize),
      Z = groundZ,
      Turns = turns
    };

    private static Entry Prop(
      ulong id, uint kind, (int X, int Y) tile, int groundZ, uint heightDm, uint halfLengthDm, uint halfWidthDm) => new()
    {
      EntityId = id,
      Kind = kind,
      LocalX = (uint)(tile.X - Column.X * WorldLayout.ChunkSize),
      LocalY = (uint)(tile.Y - Column.Y * WorldLayout.ChunkSize),
      Z = groundZ,
      HeightDm = heightDm,
      HalfLengthDm = halfLengthDm,
      HalfWidthDm = halfWidthDm,
      Growth = GrowthStage.Grown
    };

    private static ChunkPos PosOf(ChunkKey key) => new() { X = key.X, Y = key.Y, Z = key.Z };
  }
}
