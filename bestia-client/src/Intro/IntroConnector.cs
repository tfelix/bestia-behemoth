using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Bnet.Message.Master;
using Godot;

namespace BestiaBehemothClient.Intro
{
  /// <summary>Lets GDScript start the intro: <see cref="LocalZone"/> is plain C#, which GDScript cannot create.</summary>
  [GlobalClass]
  public partial class IntroConnector : RefCounted
  {
    /// <summary>A story effect with no server message, for <c>intro_stage.gd</c> to play.</summary>
    [Signal]
    public delegate void CueEventHandler(string name);

    public Error Connect(BnetSocket socket) =>
      socket.ConnectToLocalZone(new LocalZone(IntroMap.Build(), name => EmitSignal(SignalName.Cue, name)));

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
