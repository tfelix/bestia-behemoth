using Godot;

namespace BestiaBehemothClient.Bnet.Message.Settlement
{
  /// <summary>One town work: its goal, how much is given, and its plaque.</summary>
  [GlobalClass]
  public partial class TownWorkEntry : GodotObject
  {
    /// <summary>The server's TownWork name, such as <c>POST_OFFICE_UPGRADE</c>, which the client words.</summary>
    [Export] public string Work { get; set; } = "";
    [Export] public long Goal { get; set; }
    [Export] public long Donated { get; set; }
    [Export] public bool Built { get; set; }

    /// <summary>What the viewer gave to it.</summary>
    [Export] public long Yours { get; set; }

    /// <summary>The numbers the work's description fills in, in order.</summary>
    [Export] public Godot.Collections.Array<long> Terms { get; set; } = [];

    /// <summary>The plaque, biggest donors first; <see cref="DonorCoins"/> runs alongside.</summary>
    [Export] public Godot.Collections.Array<string> DonorNames { get; set; } = [];
    [Export] public Godot.Collections.Array<long> DonorCoins { get; set; } = [];

    public static TownWorkEntry FromProto(global::Protocol.TownWorkEntry proto)
    {
      var entry = new TownWorkEntry
      {
        Work = proto.Work,
        Goal = proto.Goal,
        Donated = proto.Donated,
        Built = proto.Built,
        Yours = proto.Yours
      };
      foreach (var term in proto.Terms)
      {
        entry.Terms.Add(term);
      }
      foreach (var donor in proto.Donors)
      {
        entry.DonorNames.Add(donor.Name);
        entry.DonorCoins.Add(donor.Coins);
      }
      return entry;
    }
  }
}
