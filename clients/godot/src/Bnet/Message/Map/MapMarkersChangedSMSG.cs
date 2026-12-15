using Godot;

namespace BestiaBehemothClient.Bnet.Message.Map
{
  /// <summary>
  /// The map's markers changed. The map asks the api-server for its marker tiles again, passing the revision.
  /// </summary>
  [GlobalClass]
  public partial class MapMarkersChangedSMSG : ISMSG
  {
    [Export] public long Revision { get; set; }

    public static MapMarkersChangedSMSG FromProto(global::Protocol.MapMarkersChangedSMSG proto)
    {
      return new MapMarkersChangedSMSG { Revision = proto.Revision };
    }
  }
}
