using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Postal
{
  /// <summary>Sends a letter by pigeon to the master with this name.</summary>
  [Godot.GlobalClass]
  public partial class SendLetterCMSG : ICMSG
  {
    public string RecipientName { get; set; } = "";
    public string Subject { get; set; } = "";
    public string Body { get; set; } = "";

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        SendLetter = new global::Protocol.SendLetterCMSG
        {
          RecipientName = RecipientName,
          Subject = Subject,
          Body = Body
        }
      };
    }
  }
}
