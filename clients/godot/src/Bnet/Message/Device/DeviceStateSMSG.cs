using Godot;

namespace BestiaBehemothClient.Bnet.Message.Device
{
  /// <summary>
  /// A device its owner loads and comes back to later, such as a Mana Harvester. One window draws every device from
  /// this alone. See <c>device_state_smsg.proto</c>.
  /// </summary>
  [GlobalClass]
  public partial class DeviceStateSMSG : ISMSG
  {
    [Export] public ulong StructureId { get; set; }

    /// <summary>The device's StaticEntityKind name, such as MANA_HARVESTER.</summary>
    [Export] public string Kind { get; set; } = "";

    /// <summary>The owner has just clicked it: open the window. An update leaves the window as it is.</summary>
    [Export] public bool Opened { get; set; }

    [Export] public Godot.Collections.Array<DeviceInputInfo> Inputs { get; set; } = [];

    [Export] public Godot.Collections.Array<DeviceJobInfo> Jobs { get; set; } = [];

    /// <summary>In the order a take names them.</summary>
    [Export] public Godot.Collections.Array<DeviceStackInfo> Output { get; set; } = [];

    /// <summary>Items the output holds at most, over every stack; 0 for a device without one.</summary>
    [Export] public uint OutputCapacity { get; set; }

    /// <summary>"none", "output_full", "no_input", "no_mana" or "no_bestia_slot", so GDScript can match without the enum.</summary>
    [Export] public string PauseName { get; set; } = "none";

    public static DeviceStateSMSG FromProto(global::Protocol.DeviceStateSMSG proto)
    {
      var message = new DeviceStateSMSG
      {
        StructureId = proto.StructureId,
        Kind = proto.Kind,
        Opened = proto.Opened,
        OutputCapacity = proto.OutputCapacity,
        PauseName = proto.Pause switch
        {
          global::Protocol.DevicePause.OutputFull => "output_full",
          global::Protocol.DevicePause.NoInput => "no_input",
          global::Protocol.DevicePause.NoMana => "no_mana",
          global::Protocol.DevicePause.NoBestiaSlot => "no_bestia_slot",
          _ => "none"
        }
      };

      foreach (var input in proto.Inputs)
      {
        var info = new DeviceInputInfo
        {
          ItemId = input.ItemId,
          Amount = input.Amount,
          Capacity = input.Capacity,
          UniqueId = input.UniqueId,
          Takeable = input.Takeable,
          Egg = Breeding.BestiaEggInfo.FromProto(input.Egg)
        };
        foreach (var accepted in input.Accepts)
        {
          info.Accepts.Add(accepted);
        }
        message.Inputs.Add(info);
      }

      foreach (var job in proto.Jobs)
      {
        message.Jobs.Add(new DeviceJobInfo { ItemId = job.ItemId, DoneMillis = job.DoneMillis, TotalMillis = job.TotalMillis });
      }

      foreach (var stack in proto.Output)
      {
        message.Output.Add(new DeviceStackInfo { ItemId = stack.ItemId, Amount = stack.Amount });
      }

      return message;
    }

    public override string ToString() => $"DeviceStateSMSG(Structure={StructureId}, Kind={Kind}, Opened={Opened}, Pause={PauseName})";
  }
}
