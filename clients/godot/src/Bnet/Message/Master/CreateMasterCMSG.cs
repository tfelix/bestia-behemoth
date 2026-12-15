using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>
  /// Message for creating a new master (character) on the server.
  /// The result is reported back via OperationSuccess / OperationError.
  /// </summary>
  [Godot.GlobalClass]
  public partial class CreateMasterCMSG : ICMSG
  {
    [Export]
    public string Name { get; set; } = "";

    /// <summary>Selected body type, matching the proto BodyType enum value.</summary>
    [Export]
    public int Body { get; set; } = 0;

    /// <summary>Selected face, matching the proto Face enum value.</summary>
    [Export]
    public int Face { get; set; } = 0;

    /// <summary>Selected hairstyle, matching the proto Hairstyle enum value.</summary>
    [Export]
    public int Hair { get; set; } = 0;

    [Export]
    public Godot.Color HairColor { get; set; } = Colors.Black;

    [Export]
    public Godot.Color SkinColor { get; set; } = Colors.Black;

    /// <summary>Id of the MasterSpawnPointCandidate the player chose. 0 falls back to the world default.</summary>
    [Export]
    public uint SpawnPointId { get; set; } = 0;

    /// <summary>
    /// The account slot, counted from 0, the new master is pinned to: the empty slot the player clicked.
    /// The server refuses a slot the account does not have or that already holds a master.
    /// </summary>
    [Export]
    public uint Slot { get; set; } = 0;

    /// <summary>
    /// The starting effort value per attribute, as distributed on the creation screen. The server
    /// re-validates that these spend the creation budget exactly and refuses the request otherwise,
    /// so the creation screen must not send a partial distribution.
    /// </summary>
    [Export]
    public int Strength { get; set; } = 0;

    [Export]
    public int Agility { get; set; } = 0;

    [Export]
    public int Vitality { get; set; } = 0;

    [Export]
    public int Intelligence { get; set; } = 0;

    [Export]
    public int Dexterity { get; set; } = 0;

    [Export]
    public int Willpower { get; set; } = 0;

    public override Envelope ToEnvelope()
    {
      var createMaster = new global::Protocol.CreateMasterCMSG
      {
        Name = Name,
        Body = (global::Protocol.BodyType)Body,
        Face = (global::Protocol.Face)Face,
        Hair = (global::Protocol.Hairstyle)Hair,
        SkinColor = ToProtoColor(SkinColor),
        HairColor = ToProtoColor(HairColor),
        SpawnPointId = SpawnPointId,
        Slot = Slot,
        EffortValues = new global::Protocol.EffortValues
        {
          Strength = (uint)Strength,
          Agility = (uint)Agility,
          Vitality = (uint)Vitality,
          Intelligence = (uint)Intelligence,
          Dexterity = (uint)Dexterity,
          Willpower = (uint)Willpower
        }
      };

      return new Envelope
      {
        CreateMaster = createMaster
      };
    }

    /// <summary>
    /// Converts a Godot Color (float channels 0..1) into a protobuf Color (0..255 channels).
    /// </summary>
    private static global::Protocol.Color ToProtoColor(Godot.Color color)
    {
      return new global::Protocol.Color
      {
        R = (uint)Mathf.Clamp(Mathf.RoundToInt(color.R * 255f), 0, 255),
        G = (uint)Mathf.Clamp(Mathf.RoundToInt(color.G * 255f), 0, 255),
        B = (uint)Mathf.Clamp(Mathf.RoundToInt(color.B * 255f), 0, 255)
      };
    }
  }
}
