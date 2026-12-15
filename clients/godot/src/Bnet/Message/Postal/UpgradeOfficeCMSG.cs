using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>Pays in toward a player post office's next level and works on it; sent again, stops the work.</summary>
  [Godot.GlobalClass]
  public partial class UpgradeOfficeCMSG : ICMSG
  {
    public ulong PostmasterEntityId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope { UpgradeOffice = new global::Protocol.UpgradeOfficeCMSG { PostmasterEntityId = PostmasterEntityId } };
    }
  }
}
