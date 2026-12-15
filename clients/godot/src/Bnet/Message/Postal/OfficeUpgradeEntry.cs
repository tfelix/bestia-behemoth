using Godot;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>The next level of a player town's post office: what is paid in and how much work is done.</summary>
  /// <remarks>Its own file because Godot registers one <c>[GlobalClass]</c> per C# file, see <c>ShopEntry</c>.</remarks>
  [GlobalClass]
  public partial class OfficeUpgradeEntry : GodotObject
  {
    [Export] public int ToLevel { get; set; }

    /// <summary>Item ids, with <see cref="Needed"/> and <see cref="Held"/> at the same index. Gold is the coin item.</summary>
    [Export] public Godot.Collections.Array<long> ItemIds { get; set; } = [];
    [Export] public Godot.Collections.Array<int> Needed { get; set; } = [];
    [Export] public Godot.Collections.Array<int> Held { get; set; } = [];
    [Export] public float WorkDoneSeconds { get; set; }
    [Export] public float WorkSeconds { get; set; }

    /// <summary>The town level it needs: VILLAGE, TOWN or CITY.</summary>
    [Export] public string NeedsLevel { get; set; } = "";
    [Export] public bool TownIsReady { get; set; }

    public static OfficeUpgradeEntry FromProto(global::Protocol.OfficeUpgrade proto)
    {
      var entry = new OfficeUpgradeEntry
      {
        ToLevel = proto.ToLevel,
        WorkDoneSeconds = proto.WorkDoneSeconds,
        WorkSeconds = proto.WorkSeconds,
        NeedsLevel = proto.NeedsLevel,
        TownIsReady = proto.TownIsReady
      };
      foreach (var material in proto.Materials)
      {
        entry.ItemIds.Add((long)material.ItemId);
        entry.Needed.Add(material.Needed);
        entry.Held.Add(material.Held);
      }

      return entry;
    }
  }
}
