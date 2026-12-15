using Godot;

namespace BestiaBehemothClient.Bnet.Message.Crafting
{
  /// <summary>A mining shaft's ore left in reach and its miner. See <c>mining_shaft_smsg.proto</c>.</summary>
  [GlobalClass]
  public partial class MiningShaftSMSG : ISMSG
  {
    [Export] public ulong StructureId { get; set; }

    /// <summary>The owner has just clicked it: open the window. An update leaves the window as it is.</summary>
    [Export] public bool Opened { get; set; }

    /// <summary>Item id -> lumps of that ore left in reach, ground the shaft may not dig included.</summary>
    [Export] public Godot.Collections.Dictionary<uint, uint> Ore { get; set; } = [];

    /// <summary>The bestia that digs, or 0 when any free miner may take the shaft.</summary>
    [Export] public ulong WorkerEntityId { get; set; }

    /// <summary>The owner has no Mining, so the shaft reaches no ore at all.</summary>
    [Export] public bool CannotMine { get; set; }

    public static MiningShaftSMSG FromProto(global::Protocol.MiningShaftSMSG proto)
    {
      var message = new MiningShaftSMSG
      {
        StructureId = proto.StructureId,
        Opened = proto.Opened,
        WorkerEntityId = proto.WorkerEntityId,
        CannotMine = proto.CannotMine
      };

      foreach (var count in proto.Ore)
      {
        message.Ore[count.ItemId] = count.Count;
      }

      return message;
    }
  }
}
