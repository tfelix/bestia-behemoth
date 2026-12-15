using Godot;

namespace BestiaBehemothClient.Bnet.Message.Entity
{
  /// <summary>
  /// Message for updating an entity's complete master visual component with all visual properties.
  /// Contains entity ID, name, visual ID, colors, face, body type, and hairstyle.
  /// </summary>
  [GlobalClass]
  public partial class MasterVisualComponentSMSG : EntitySMSG
  {
    /// <summary>
    /// The master's name, used to label whoever the player is looking at. It rides along with the
    /// visual because it arrives under the same broadcast rule: public, fixed for the entity's life,
    /// and needed exactly when the body shows up.
    /// </summary>
    [Export]
    public string Name { get; set; } = "";

    [Export]
    public int VisualId { get; set; } = 0;

    [Export]
    public Godot.Color SkinColor { get; set; } = Colors.White;

    [Export]
    public Godot.Color HairColor { get; set; } = Colors.Black;

    [Export]
    public int Face { get; set; } = 0; // Maps to Face enum

    [Export]
    public int Body { get; set; } = 0; // Maps to BodyType enum

    [Export]
    public int Hair { get; set; } = 0; // Maps to Hairstyle enum

    public static MasterVisualComponentSMSG FromProto(ulong entityId, global::Protocol.MasterVisualComponentSMSG protoMasterVisual)
    {
      // Convert protobuf Color to Godot Color
      var skinColor = new Godot.Color(
        protoMasterVisual.SkinColor.R / 255.0f,
        protoMasterVisual.SkinColor.G / 255.0f,
        protoMasterVisual.SkinColor.B / 255.0f
      );

      var hairColor = new Godot.Color(
        protoMasterVisual.HairColor.R / 255.0f,
        protoMasterVisual.HairColor.G / 255.0f,
        protoMasterVisual.HairColor.B / 255.0f
      );

      return new MasterVisualComponentSMSG
      {
        EntityId = entityId,
        Name = protoMasterVisual.Name,
        SkinColor = skinColor,
        HairColor = hairColor,
        Face = (int)protoMasterVisual.Face,
        Body = (int)protoMasterVisual.Body,
        Hair = (int)protoMasterVisual.Hair
      };
    }
  }
}
