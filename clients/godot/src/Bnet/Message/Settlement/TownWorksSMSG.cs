using Godot;

namespace BestiaBehemothClient.Bnet.Message.Settlement
{
  /// <summary>A town sign's window: the town's works, how far each is funded, and who gave most.</summary>
  [GlobalClass]
  public partial class TownWorksSMSG : ISMSG
  {
    [Export] public ulong SignEntityId { get; set; }
    [Export] public string TownName { get; set; } = "";
    [Export] public Godot.Collections.Array<TownWorkEntry> Works { get; set; } = [];

    /// <summary>The smallest donation the sign takes, unless the work needs less.</summary>
    [Export] public long MinDonation { get; set; }

    /// <summary>Every full share one master gives to one work earns honor, at most <see cref="MaxHonorPerWork"/> times.</summary>
    [Export] public long CoinsPerHonor { get; set; }
    [Export] public int MaxHonorPerWork { get; set; }

    public static TownWorksSMSG FromProto(global::Protocol.TownWorksSMSG proto)
    {
      var window = new TownWorksSMSG
      {
        SignEntityId = proto.SignEntityId,
        TownName = proto.TownName,
        MinDonation = proto.MinDonation,
        CoinsPerHonor = proto.CoinsPerHonor,
        MaxHonorPerWork = (int)proto.MaxHonorPerWork
      };
      foreach (var work in proto.Works)
      {
        window.Works.Add(TownWorkEntry.FromProto(work));
      }
      return window;
    }
  }
}
