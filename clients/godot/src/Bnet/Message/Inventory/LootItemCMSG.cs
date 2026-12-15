using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Inventory
{
  [Godot.GlobalClass]
  public partial class LootItemCMSG : ICMSG
  {
    public ulong EntityId { get; set; }

    public override Envelope ToEnvelope()
    {
      var lootItem = new global::Protocol.LootItemCMSG
      {
        EntityId = EntityId
      };

      return new Envelope
      {
        LootItem = lootItem
      };
    }
  }
}
