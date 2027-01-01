using System.Linq;
using Godot;

namespace BestiaBehemothClient.Game.World.Prefabs
{
  /// <summary>
  /// Publishes a <see cref="BuildingCutaway"/> to every shader with <c>building_cutaway.gdshaderinc</c>: the building
  /// pieces that dissolve, and the rain that stays out of the open room.
  /// </summary>
  public sealed class BuildingCutawayGlobals
  {
    private static readonly StringName Footprints = "cutaway_footprints";
    private static readonly StringName Cuts = "cutaway_cuts";
    private static readonly StringName[] Rooms = { "cutaway_room_0", "cutaway_room_1" };

    /// <summary>Over everything, for an opening that cuts nothing. A shader cannot take infinity.</summary>
    private const float NoCut = 1e6f;

    private readonly BuildingCutaway _cutaway;
    private readonly BuildingFootprint[] _published;
    private readonly ImageTexture _texture;
    private readonly byte[] _masks;

    public BuildingCutawayGlobals(BuildingCutaway cutaway)
    {
      _cutaway = cutaway;
      _published = new BuildingFootprint[cutaway.Openings.Count];
      _masks = new byte[BuildingFootprint.MaskSize * BuildingFootprint.MaskSize * cutaway.Openings.Count];
      _texture = ImageTexture.CreateFromImage(Pixels());
      RenderingServer.GlobalShaderParameterSet(Footprints, _texture);
    }

    public void Publish()
    {
      PublishMasks();

      var openings = _cutaway.Openings;
      RenderingServer.GlobalShaderParameterSet(Cuts, new Vector4(
        Mathf.Min(openings[0].Height, NoCut), openings[0].Fade, Mathf.Min(openings[1].Height, NoCut), openings[1].Fade));
      for (var i = 0; i < openings.Count; i++)
      {
        var building = openings[i].Building;
        RenderingServer.GlobalShaderParameterSet(Rooms[i], building == null
          ? Vector4.Zero
          : new Vector4(building.MaskX, building.MaskY, openings[i].WallTop, openings[i].Openness));
      }
    }

    /// <summary>Closes every building, for a world that is being left.</summary>
    public static void Unpublish()
    {
      RenderingServer.GlobalShaderParameterSet(Cuts, new Vector4(NoCut, 0f, NoCut, 0f));
      foreach (var room in Rooms)
      {
        RenderingServer.GlobalShaderParameterSet(room, Vector4.Zero);
      }
    }

    private void PublishMasks()
    {
      var buildings = _cutaway.Openings.Select(o => o.Building).ToArray();
      var isStale = false;
      for (var i = 0; i < buildings.Length; i++)
      {
        if (buildings[i] == null || ReferenceEquals(buildings[i], _published[i]))
        {
          continue;
        }

        var mask = buildings[i].Mask();
        mask.CopyTo(_masks, i * mask.Length);
        _published[i] = buildings[i];
        isStale = true;
      }

      if (isStale)
      {
        _texture.Update(Pixels());
      }
    }

    /// <summary>The openings' masks one under the other.</summary>
    private Image Pixels() => Image.CreateFromData(
      BuildingFootprint.MaskSize, BuildingFootprint.MaskSize * _published.Length, false, Image.Format.R8, _masks);
  }
}
