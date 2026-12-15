using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Settlement
{
  [Godot.GlobalClass]
  public partial class AnswerSettlementOfferCMSG : ICMSG
  {
    public ulong SettlementId { get; set; }

    public bool Accept { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        AnswerSettlementOffer = new global::Protocol.AnswerSettlementOfferCMSG { SettlementId = SettlementId, Accept = Accept }
      };
    }
  }
}
