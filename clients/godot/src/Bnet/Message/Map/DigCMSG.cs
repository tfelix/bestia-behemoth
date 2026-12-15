using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Map
{
  /// <summary>
  /// Starts digging at a ground tile with the shovel or pickaxe in the right hand.
  /// </summary>
  [Godot.GlobalClass]
  public partial class DigCMSG : ICMSG
  {
    [Export] public Vector3 Position { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        Dig = new global::Protocol.DigCMSG { Position = Vec3Convert.ToProto(Position) }
      };
    }
  }
}
