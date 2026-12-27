using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Bnet.Message.Master;
using BestiaBehemothClient.Game.World.Prefabs;
using Godot;

namespace BestiaBehemothClient.Intro
{
  /// <summary>Lets GDScript start the intro: <see cref="LocalZone"/> is plain C#, which GDScript cannot create.</summary>
  [GlobalClass]
  public partial class IntroConnector : RefCounted
  {
    /// <summary>
    /// A story effect with no server message, for <c>intro_stage.gd</c> to play: by name, and for one that lands
    /// somewhere, at a point of the world (in Godot's axes; <see cref="Vector3.Inf"/> when it lands nowhere).
    /// </summary>
    [Signal]
    public delegate void CueEventHandler(string name, Vector3 at);

    private readonly IntroMap _map = IntroMap.Build(PrefabCatalogue.Shared);

    private LocalZone _zone;

    public Error Connect(BnetSocket socket)
    {
      _zone = new LocalZone(_map, cue => EmitSignal(SignalName.Cue, cue.Name, PointOf(cue)));
      return socket.ConnectToLocalZone(_zone);
    }

    /// <inheritdoc cref="LocalZone.WalkInto"/>
    public void WalkInto(Vector2I tile) => _zone?.WalkInto(tile.X, tile.Y);

    /// <inheritdoc cref="IntroStory.OnOpeningPlayed"/>
    public void OpeningPlayed() => _zone?.OpeningPlayed();

    /// <inheritdoc cref="IntroStory.OnBladeAbsorbed"/>
    public void BladeAbsorbed() => _zone?.BladeAbsorbed();

    /// <summary>The middle of a cue's tile, on the ground, as Godot places it: x east, y up, z south.</summary>
    private static Vector3 PointOf(IntroCue cue) => cue.Tile is { } tile
      ? new Vector3(tile.X + 0.5f, IntroMap.GroundZ, tile.Y + 0.5f)
      : Vector3.Inf;

    /// <summary>The chest in the house, so a hint can point at it.</summary>
    public long ChestEntityId => (long)IntroHouse.ChestId;

    public long BedEntityId => (long)IntroHouse.BedId;

    /// <summary>The apple by the table, so a hint can point at it.</summary>
    public long AppleEntityId => (long)IntroHouse.AppleEntityId;

    /// <summary>The forest tree the chopping hint points at.</summary>
    public long HintTreeEntityId => (long)_map.HintTreeId;

    /// <summary>The floor inside the home's walls, in Godot's x and z, for the intro scene to lay boards on.</summary>
    public Rect2 HouseFloor => new(
      IntroHouse.Room.Left, IntroHouse.Room.Top,
      IntroHouse.Room.Right - IntroHouse.Room.Left + 1, IntroHouse.Room.Bottom - IntroHouse.Room.Top + 1);

    /// <summary>The field Dörthe works on, in Godot's x and z, for the intro scene to plant.</summary>
    public Rect2 TurnipField => new(
      IntroLayout.Field.Left, IntroLayout.Field.Top,
      IntroLayout.Field.Right - IntroLayout.Field.Left + 1, IntroLayout.Field.Bottom - IntroLayout.Field.Top + 1);

    /// <summary>The height of all open ground, the home's earth floor among it.</summary>
    public float GroundY => IntroMap.GroundZ;

    /// <summary>Dörthe, so the intro can make a click on her start a talk.</summary>
    public long DoertheEntityId => (long)IntroDoerthe.EntityId;

    /// <summary>The Herald, for the effects around him.</summary>
    public long HeraldEntityId => (long)IntroHerald.EntityId;

    /// <summary>What master selection would have handed over for the premade master.</summary>
    public MasterInfo Master()
    {
      var visual = IntroMaster.Visual();

      return new MasterInfo
      {
        MasterId = IntroMaster.MasterId,
        Name = IntroMaster.Name,
        Level = IntroMaster.Level,
        BodyType = (int)visual.Body,
        Face = (int)visual.Face,
        Hair = (int)visual.Hair,
        SkinColor = Color.Color8((byte)visual.SkinColor.R, (byte)visual.SkinColor.G, (byte)visual.SkinColor.B),
        HairColor = Color.Color8((byte)visual.HairColor.R, (byte)visual.HairColor.G, (byte)visual.HairColor.B)
      };
    }
  }
}
