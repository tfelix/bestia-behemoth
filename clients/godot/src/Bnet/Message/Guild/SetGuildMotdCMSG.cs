using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Guild
{
  /// <summary>Replaces the guild's message of the day; both empty clears it.</summary>
  [Godot.GlobalClass]
  public partial class SetGuildMotdCMSG : ICMSG
  {
    public string Title { get; set; } = string.Empty;

    public string Body { get; set; } = string.Empty;

    public override Envelope ToEnvelope()
    {
      return new Envelope
      {
        SetGuildMotd = new global::Protocol.SetGuildMotdCMSG
        {
          Title = Title,
          Body = Body
        }
      };
    }
  }
}
