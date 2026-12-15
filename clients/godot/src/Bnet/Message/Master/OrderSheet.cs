using Protocol;
using Godot;
using Godot.Collections;
using Wire = Protocol.SetBestiaAiConfigCMSG;

namespace BestiaBehemothClient.Bnet.Message.Master
{
  /// <summary>
  /// A whole set of bestia orders as the orders window edits it. Enums are the proto ordinals of
  /// <c>SetBestiaAiConfigCMSG</c>; a missing override key or a place id of 0 means "not set".
  /// </summary>
  [GlobalClass]
  public partial class OrderSheet : RefCounted
  {
    public static readonly string[] OverrideKeys =
      ["retreat_below_health_pct", "eat_below_stamina_pct", "heal_below_health_pct", "haul_at_load_pct", "area_radius"];

    [Export] public int Job { get; set; }
    [Export] public int Courage { get; set; }
    /// <summary>0 for none.</summary>
    [Export] public int FallbackJob { get; set; }
    /// <summary>Keyed by <see cref="OverrideKeys"/>; only the numbers that are set.</summary>
    [Export] public Dictionary Overrides { get; set; } = new();
    /// <summary>Each with <c>condition</c>, <c>action</c> and <c>threshold</c>, which is -1 where the condition takes none.</summary>
    [Export] public Array<Dictionary> Rules { get; set; } = new();
    [Export] public ulong AreaPlaceId { get; set; }
    [Export] public ulong ChestPlaceId { get; set; }
    /// <summary>Item ids it never uses to look after itself, even where they would qualify.</summary>
    [Export] public Array<long> NeverUse { get; set; } = new();
    /// <summary>Item ids it may use on top of common food and bandages.</summary>
    [Export] public Array<long> AlsoUse { get; set; } = new();
    /// <summary>The <c>GatherFilter.GatherCategory</c> ordinals a gatherer leaves alone.</summary>
    [Export] public Array<int> GatherSkip { get; set; } = new();
    /// <summary>Item ids; with any set, a gatherer takes only what yields one of them.</summary>
    [Export] public Array<long> GatherOnlyItems { get; set; } = new();
    /// <summary>The bestia's own, so a preset's sheet leaves it false.</summary>
    [Export] public bool StaysOutOfFights { get; set; }
    /// <summary>A carrier's route: the chest places it carries from and to, 0 for none.</summary>
    [Export] public ulong RouteFrom { get; set; }
    [Export] public ulong RouteTo { get; set; }
    /// <summary>The route ends in the guild's storage instead of at <see cref="RouteTo"/>.</summary>
    [Export] public bool RouteToGuildStorage { get; set; }
    /// <summary>Item ids it carries; none for everything but food and bandages.</summary>
    [Export] public Array<long> RouteCarry { get; set; } = new();
    /// <summary>The item it brings back to keep <see cref="RouteKeepAmount"/> of it at the start; 0 for none.</summary>
    [Export] public long RouteKeepItem { get; set; }
    [Export] public int RouteKeepAmount { get; set; }
    /// <summary>The <c>Route.LeaveWhen</c> ordinal: a full load waits, or anything.</summary>
    [Export] public int RouteLeaveWhen { get; set; }

    /// <summary>A copy the window can edit without changing what it was sent.</summary>
    public OrderSheet Copy()
    {
      var copy = new OrderSheet
      {
        Job = Job,
        Courage = Courage,
        FallbackJob = FallbackJob,
        Overrides = Overrides.Duplicate(),
        AreaPlaceId = AreaPlaceId,
        ChestPlaceId = ChestPlaceId,
        NeverUse = NeverUse.Duplicate(),
        AlsoUse = AlsoUse.Duplicate(),
        GatherSkip = GatherSkip.Duplicate(),
        GatherOnlyItems = GatherOnlyItems.Duplicate(),
        StaysOutOfFights = StaysOutOfFights,
        RouteFrom = RouteFrom,
        RouteTo = RouteTo,
        RouteToGuildStorage = RouteToGuildStorage,
        RouteCarry = RouteCarry.Duplicate(),
        RouteKeepItem = RouteKeepItem,
        RouteKeepAmount = RouteKeepAmount,
        RouteLeaveWhen = RouteLeaveWhen,
      };
      foreach (var rule in Rules)
      {
        copy.Rules.Add(rule.Duplicate());
      }

      return copy;
    }

    public static OrderSheet FromProto(global::Protocol.OrderSheet proto)
    {
      return Of(
        proto.Job, proto.Courage, proto.FallbackJob, proto.Overrides, proto.Rules,
        proto.HasAreaPlaceId ? proto.AreaPlaceId : 0, proto.HasChestPlaceId ? proto.ChestPlaceId : 0, proto.CareItems,
        proto.GatherFilter, proto.Route
      );
    }

    /// <summary>The sheet of orders as the server sent them for one bestia.</summary>
    public static OrderSheet FromProto(global::Protocol.BestiaAiConfigSMSG proto)
    {
      var sheet = Of(
        proto.Job, proto.Courage, proto.FallbackJob, proto.Overrides, proto.Rules,
        proto.HasAreaPlaceId ? proto.AreaPlaceId : 0, proto.HasChestPlaceId ? proto.ChestPlaceId : 0, proto.CareItems,
        proto.GatherFilter, proto.Route
      );
      sheet.StaysOutOfFights = proto.StaysOutOfFights;

      return sheet;
    }

    private static OrderSheet Of(
      Wire.Types.Job job,
      Wire.Types.Courage courage,
      Wire.Types.Job fallbackJob,
      Wire.Types.Overrides overrides,
      global::System.Collections.Generic.IEnumerable<Wire.Types.Rule> rules,
      ulong areaPlaceId,
      ulong chestPlaceId,
      Wire.Types.CareItems careItems,
      Wire.Types.GatherFilter gatherFilter,
      Wire.Types.Route route)
    {
      var sheet = new OrderSheet
      {
        Job = (int)job,
        Courage = (int)courage,
        FallbackJob = (int)fallbackJob,
        Overrides = OverridesFromProto(overrides),
        AreaPlaceId = areaPlaceId,
        ChestPlaceId = chestPlaceId,
      };
      foreach (var rule in rules)
      {
        sheet.Rules.Add(RuleFromProto(rule));
      }
      if (careItems != null)
      {
        foreach (var itemId in careItems.NeverUse) sheet.NeverUse.Add((long)itemId);
        foreach (var itemId in careItems.AlsoUse) sheet.AlsoUse.Add((long)itemId);
      }
      if (gatherFilter != null)
      {
        foreach (var category in gatherFilter.Skip) sheet.GatherSkip.Add((int)category);
        foreach (var itemId in gatherFilter.OnlyItems) sheet.GatherOnlyItems.Add((long)itemId);
      }
      if (route != null)
      {
        sheet.RouteFrom = route.HasFromPlaceId ? route.FromPlaceId : 0;
        sheet.RouteTo = route.HasToPlaceId ? route.ToPlaceId : 0;
        sheet.RouteToGuildStorage = route.ToGuildStorage;
        foreach (var itemId in route.Carry) sheet.RouteCarry.Add((long)itemId);
        sheet.RouteKeepItem = route.HasKeepItemId ? (long)route.KeepItemId : 0;
        sheet.RouteKeepAmount = route.KeepAmount;
        sheet.RouteLeaveWhen = (int)route.LeaveWhen;
      }

      return sheet;
    }

    public global::Protocol.OrderSheet ToProto()
    {
      var proto = new global::Protocol.OrderSheet
      {
        Job = (Wire.Types.Job)Job,
        Courage = (Wire.Types.Courage)Courage,
        FallbackJob = (Wire.Types.Job)FallbackJob,
        Overrides = OverridesToProto(Overrides),
        CareItems = CareItemsToProto(),
        GatherFilter = GatherFilterToProto(),
        Route = RouteToProto(),
      };
      proto.Rules.AddRange(RulesToProto());
      if (AreaPlaceId != 0) proto.AreaPlaceId = AreaPlaceId;
      if (ChestPlaceId != 0) proto.ChestPlaceId = ChestPlaceId;

      return proto;
    }

    public global::System.Collections.Generic.IEnumerable<Wire.Types.Rule> RulesToProto()
    {
      foreach (var rule in Rules)
      {
        var wire = new Wire.Types.Rule
        {
          Condition = (Wire.Types.Rule.Types.Condition)(int)rule["condition"],
          Action = (Wire.Types.Rule.Types.Action)(int)rule["action"],
        };
        var threshold = (int)rule["threshold"];
        if (threshold >= 0) wire.Threshold = threshold;
        yield return wire;
      }
    }

    public Wire.Types.CareItems CareItemsToProto()
    {
      var proto = new Wire.Types.CareItems();
      foreach (var itemId in NeverUse) proto.NeverUse.Add((ulong)itemId);
      foreach (var itemId in AlsoUse) proto.AlsoUse.Add((ulong)itemId);
      return proto;
    }

    /// <summary>Unset ends stay unset; an amount to keep goes only with an item to keep.</summary>
    public Wire.Types.Route RouteToProto()
    {
      var proto = new Wire.Types.Route
      {
        LeaveWhen = (Wire.Types.Route.Types.LeaveWhen)RouteLeaveWhen,
        ToGuildStorage = RouteToGuildStorage,
      };
      if (RouteFrom != 0) proto.FromPlaceId = RouteFrom;
      if (RouteTo != 0 && !RouteToGuildStorage) proto.ToPlaceId = RouteTo;
      foreach (var itemId in RouteCarry) proto.Carry.Add((ulong)itemId);
      if (RouteKeepItem != 0)
      {
        proto.KeepItemId = (ulong)RouteKeepItem;
        proto.KeepAmount = RouteKeepAmount;
      }

      return proto;
    }

    public Wire.Types.GatherFilter GatherFilterToProto()
    {
      var proto = new Wire.Types.GatherFilter();
      foreach (var category in GatherSkip) proto.Skip.Add((Wire.Types.GatherFilter.Types.GatherCategory)category);
      foreach (var itemId in GatherOnlyItems) proto.OnlyItems.Add((ulong)itemId);
      return proto;
    }

    public static Dictionary OverridesFromProto(Wire.Types.Overrides proto)
    {
      var overrides = new Dictionary();
      if (proto == null) return overrides;

      if (proto.HasRetreatBelowHealthPct) overrides[OverrideKeys[0]] = proto.RetreatBelowHealthPct;
      if (proto.HasEatBelowStaminaPct) overrides[OverrideKeys[1]] = proto.EatBelowStaminaPct;
      if (proto.HasHealBelowHealthPct) overrides[OverrideKeys[2]] = proto.HealBelowHealthPct;
      if (proto.HasHaulAtLoadPct) overrides[OverrideKeys[3]] = proto.HaulAtLoadPct;
      if (proto.HasAreaRadius) overrides[OverrideKeys[4]] = proto.AreaRadius;
      return overrides;
    }

    public static Wire.Types.Overrides OverridesToProto(Dictionary overrides)
    {
      var proto = new Wire.Types.Overrides();
      if (overrides.TryGetValue(OverrideKeys[0], out var retreat)) proto.RetreatBelowHealthPct = (int)retreat;
      if (overrides.TryGetValue(OverrideKeys[1], out var eat)) proto.EatBelowStaminaPct = (int)eat;
      if (overrides.TryGetValue(OverrideKeys[2], out var heal)) proto.HealBelowHealthPct = (int)heal;
      if (overrides.TryGetValue(OverrideKeys[3], out var haul)) proto.HaulAtLoadPct = (int)haul;
      if (overrides.TryGetValue(OverrideKeys[4], out var radius)) proto.AreaRadius = (int)radius;
      return proto;
    }

    private static Dictionary RuleFromProto(Wire.Types.Rule rule)
    {
      return new Dictionary
      {
        ["condition"] = (int)rule.Condition,
        ["action"] = (int)rule.Action,
        ["threshold"] = rule.HasThreshold ? rule.Threshold : -1,
      };
    }
  }
}
