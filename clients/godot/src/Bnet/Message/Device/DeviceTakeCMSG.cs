using Protocol;

namespace BestiaBehemothClient.Bnet.Message.Device
{
  /// <summary>
  /// Takes items out of the master's device into their bag. Set exactly one: <see cref="AllOutput"/>, an
  /// <see cref="Output"/> stack index, or an <see cref="Input"/> index; -1 means not this one.
  /// </summary>
  [Godot.GlobalClass]
  public partial class DeviceTakeCMSG : ICMSG
  {
    public ulong StructureId { get; set; }
    public int Output { get; set; } = -1;
    public bool AllOutput { get; set; }
    public int Input { get; set; } = -1;

    public override Envelope ToEnvelope()
    {
      var take = new global::Protocol.DeviceTakeCMSG { StructureId = StructureId };
      if (AllOutput)
      {
        take.AllOutput = true;
      }
      else if (Output >= 0)
      {
        take.Output = (uint)Output;
      }
      else if (Input >= 0)
      {
        take.Input = (uint)Input;
      }

      return new Envelope { DeviceTake = take };
    }
  }
}
