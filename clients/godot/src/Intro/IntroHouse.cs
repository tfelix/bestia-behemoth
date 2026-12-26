using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using Protocol;
using Entry = Protocol.ChunkStaticEntitiesSMSG.Types.Entry;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// The home the player wakes up in: one of the towns' longhouses on an earth floor, with a bed, a chest and a door to
  /// the south that stays shut until the player is ready to go out.
  /// </summary>
  /// <remarks>
  /// No floor pieces: items on the ground lie on the terrain, and a built floor half a voxel above it would hide them.
  /// <c>intro_stage.gd</c> lays boards flat on the earth instead, and puts the rest of the furniture in.
  /// </remarks>
  public static class IntroHouse
  {
    private const uint LonghouseId = 26;

    /// <summary>zone-server's <c>StaticEntityKind</c> ordinals.</summary>
    private const uint WallKind = 52;
    private const uint ChestKind = 58;
    private const uint BedKind = 129;

    /// <summary>The room's floor, inside its walls: as large as the longhouse.</summary>
    public static readonly TileRect Room = new(200, 198, 213, 205);

    /// <summary>The room and its walls: the ground the house stands on.</summary>
    public static readonly TileRect Footprint = new(Room.Left - 1, Room.Top - 1, Room.Right + 1, Room.Bottom + 1);

    /// <summary>The west one of the two tiles the door in the south wall is open over.</summary>
    public const int DoorX = 206;

    public static readonly ChunkKey Column = new(6, 6, 0);

    public const ulong ChestId = IntroProps.FirstPropId + 1_000;

    /// <summary>The apple is an item lying on the floor, which is an entity rather than a prop.</summary>
    public const ulong AppleEntityId = 900_001;
    public const ulong BedId = ChestId + 1;
    public const ulong ClosedDoorId = ChestId + 100;

    // Everything the player needs stands in the room's northern half: the camera looks north, and the south wall
    // hides the four rows behind it.
    public static readonly (int X, int Y) BedTile = (Room.Left + 1, Room.Top + 1);
    public static readonly (int X, int Y) ChestTile = (Room.Left + 7, Room.Top);

    /// <summary>Where the apple lies: on the floor beside the table, as items always lie on the ground.</summary>
    public static readonly (int X, int Y) AppleTile = (Room.Left + 9, Room.Top + 1);

    /// <summary>Beside the bed.</summary>
    public static readonly (int X, int Y) WakeUpTile = (BedTile.X + 1, BedTile.Y);

    public static ChunkStructuresSMSG Structures(int groundZ, bool doorOpen)
    {
      var batch = new ChunkStructuresSMSG { Pos = PosOf(Column) };
      // Turned twice, so that its door looks south. Its first corner is the south-east one then.
      batch.Prefabs.Add(new PrefabInstance
      {
        PrefabId = LonghouseId, Turns = 2, OriginX = Room.Right, OriginY = Room.Bottom, FloorZ = groundZ
      });
      if (!doorOpen)
      {
        batch.Pieces.Add(ClosedDoor(groundZ));
      }

      return batch;
    }

    public static StructureDeltaSMSG DoorOpening()
    {
      var delta = new StructureDeltaSMSG { Pos = PosOf(Column) };
      delta.Removed.Add(ClosedDoorId);
      return delta;
    }

    public static IEnumerable<Entry> Props(int groundZ)
    {
      yield return Prop(ChestId, ChestKind, ChestTile, groundZ);
      yield return Prop(BedId, BedKind, BedTile, groundZ);
    }

    /// <summary>An unseen wall in the doorway. Turned three times, a wall starts on its second tile.</summary>
    private static StructurePiece ClosedDoor(int groundZ) => new()
    {
      PieceId = ClosedDoorId,
      Kind = WallKind,
      LocalX = (uint)(DoorX + 1 - Column.X * WorldLayout.ChunkSize),
      LocalY = (uint)(Room.Bottom - Column.Y * WorldLayout.ChunkSize),
      Z = groundZ,
      Turns = 3,
      Unseen = true
    };

    private static Entry Prop(ulong id, uint kind, (int X, int Y) tile, int groundZ) => new()
    {
      EntityId = id,
      Kind = kind,
      LocalX = (uint)(tile.X - Column.X * WorldLayout.ChunkSize),
      LocalY = (uint)(tile.Y - Column.Y * WorldLayout.ChunkSize),
      Z = groundZ,
      HeightDm = 10,
      Growth = GrowthStage.Grown
    };

    private static ChunkPos PosOf(ChunkKey key) => new() { X = key.X, Y = key.Y, Z = key.Z };
  }
}
