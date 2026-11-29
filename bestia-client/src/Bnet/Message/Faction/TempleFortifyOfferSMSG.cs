using Godot;

namespace BestiaBehemothClient.Bnet.Message.Faction
{
  /// <summary>Asks a member at its Order's temple whether to pay the next step of fortification.</summary>
  [GlobalClass]
  public partial class TempleFortifyOfferSMSG : ISMSG
  {
    [Export] public ulong TempleEntityId { get; set; }
    [Export] public uint Level { get; set; }
    [Export] public uint Steps { get; set; }
    /// <summary>0 when the temple is fortified to the top.</summary>
    [Export] public long Coins { get; set; }

    public static TempleFortifyOfferSMSG FromProto(global::Bnet.TempleFortifyOfferSMSG proto)
    {
      return new TempleFortifyOfferSMSG
      {
        TempleEntityId = proto.TempleEntityId, Level = proto.Level, Steps = proto.Steps, Coins = proto.Coins
      };
    }
  }
}
