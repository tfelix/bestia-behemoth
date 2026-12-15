using Godot;

namespace BestiaBehemothClient.Bnet.Message.System
{
  /// <summary>The world stands still for this client because its server is away; the connection stays open.</summary>
  [GlobalClass]
  public partial class WorldHoldSMSG : ISMSG
  {
    [Export] public bool Held { get; set; }

    public static WorldHoldSMSG FromProto(global::Protocol.WorldHoldSMSG proto)
    {
      return new WorldHoldSMSG { Held = proto.Held };
    }
  }
}
