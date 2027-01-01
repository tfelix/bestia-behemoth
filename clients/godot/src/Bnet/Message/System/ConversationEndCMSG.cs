using Protocol;

namespace BestiaBehemothClient.Bnet.Message.System
{
  /// <summary>
  /// The player closed the conversation or walked away. The server lets the speaker go about their day again.
  /// </summary>
  [Godot.GlobalClass]
  public partial class ConversationEndCMSG : ICMSG
  {
    public ulong EntityId { get; set; }

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        ConversationEnd = new global::Protocol.ConversationEndCMSG
        {
          EntityId = EntityId
        }
      };
    }
  }
}
