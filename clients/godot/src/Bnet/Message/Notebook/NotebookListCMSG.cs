using Protocol;
using Godot;

namespace BestiaBehemothClient.Bnet.Message.Notebook
{
  /// <summary>Asks for every entry of one notebook collection; answered with a <see cref="NotebookSMSG"/>.</summary>
  [Godot.GlobalClass]
  public partial class NotebookListCMSG : ICMSG
  {
    [Export] public string Collection { get; set; } = "";

    public override Envelope ToEnvelope()
    {
      return new Envelope { NotebookList = new global::Protocol.NotebookListCMSG { Collection = Collection } };
    }
  }
}
