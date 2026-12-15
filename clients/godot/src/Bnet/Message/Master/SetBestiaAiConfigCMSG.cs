using Protocol;
using Godot.Collections;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>
  /// Gives one of the player's bestias new orders. With a <see cref="PresetId"/> it follows that preset, and only
  /// <see cref="OwnOverrides"/> of the orders are its own.
  /// </summary>
  [Godot.GlobalClass]
  public partial class SetBestiaAiConfigCMSG : ICMSG
  {
    public ulong PlayerBestiaId { get; set; }
    public OrderSheet Orders { get; set; }
    /// <summary>0 for orders of its own.</summary>
    public ulong PresetId { get; set; }
    /// <summary>Only read while it follows a preset.</summary>
    public Dictionary OwnOverrides { get; set; } = new();

    public override Envelope ToEnvelope()
    {
      var following = PresetId != 0;
      var msg = new global::Protocol.SetBestiaAiConfigCMSG
      {
        PlayerBestiaId = PlayerBestiaId,
        Job = (global::Protocol.SetBestiaAiConfigCMSG.Types.Job)Orders.Job,
        Courage = (global::Protocol.SetBestiaAiConfigCMSG.Types.Courage)Orders.Courage,
        Overrides = OrderSheet.OverridesToProto(following ? OwnOverrides : Orders.Overrides),
        StaysOutOfFights = Orders.StaysOutOfFights,
      };

      if (following)
      {
        msg.PresetId = PresetId;
      }
      else
      {
        msg.FallbackJob = (global::Protocol.SetBestiaAiConfigCMSG.Types.Job)Orders.FallbackJob;
        msg.Rules.AddRange(Orders.RulesToProto());
        if (Orders.AreaPlaceId != 0) msg.AreaPlaceId = Orders.AreaPlaceId;
        if (Orders.ChestPlaceId != 0) msg.ChestPlaceId = Orders.ChestPlaceId;
        msg.CareItems = Orders.CareItemsToProto();
        msg.GatherFilter = Orders.GatherFilterToProto();
        msg.Route = Orders.RouteToProto();
      }

      return new Envelope { SetBestiaAiConfig = msg };
    }
  }
}
