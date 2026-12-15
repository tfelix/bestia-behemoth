using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Settlement
{
  /// <summary>Starts repairing a player structure in a town, paying in from the bag, or stops it.</summary>
  [Godot.GlobalClass]
  public partial class RepairStructureCMSG : ICMSG
  {
    public ulong EntityId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope { RepairStructure = new global::Protocol.RepairStructureCMSG { EntityId = EntityId } };
    }
  }
}
