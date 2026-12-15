using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>Throws a letter away.</summary>
  [Godot.GlobalClass]
  public partial class DeleteLetterCMSG : ICMSG
  {
    public ulong LetterId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope { DeleteLetter = new global::Protocol.DeleteLetterCMSG { LetterId = LetterId } };
    }
  }
}
