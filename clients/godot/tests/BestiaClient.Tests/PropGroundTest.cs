using System.Collections.Generic;
using System.Linq;
using BestiaBehemothClient.Bnet.Message.Map;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Godot;
using Xunit;

namespace BestiaBehemothClient.Tests
{
  public class PropGroundTest
  {
    private static readonly ChunkKey Column = new(4, 7, 0);

    private readonly HashSet<int> _held = new();
    private readonly HashSet<int> _awaited = new();
    private readonly PropGround _ground = new();

    /// <summary>One in the slab above, two in the middle one and one in the slab below.</summary>
    private readonly List<ChunkStaticEntitiesSMSG.Entry> _props = new()
    {
      Prop(1, 300), Prop(2, 20), Prop(3, 40), Prop(4, -5)
    };

    [Fact]
    public void Nothing_is_drawn_before_any_ground_has_arrived()
    {
      _awaited.UnionWith(new[] { -1, 0, 1 });

      Assert.Null(Take(out _));
    }

    [Fact]
    public void The_first_slab_draws_its_props_and_each_later_one_adds_its_own()
    {
      _awaited.UnionWith(new[] { -1, 0, 1 });

      Arrive(0);
      Assert.Equal(new long[] { 2, 3 }, Take(out var replaces));
      Assert.True(replaces);

      Arrive(1);
      Assert.Equal(new long[] { 1 }, Take(out replaces));
      Assert.False(replaces);

      Arrive(-1);
      Assert.Equal(new long[] { 4 }, Take(out replaces));
      Assert.False(replaces);

      Assert.Null(Take(out _));
    }

    [Fact]
    public void A_prop_whose_ground_is_not_coming_is_drawn_with_the_first_slab_and_again_should_it_come()
    {
      _awaited.Add(1);
      Arrive(0);

      Assert.Equal(new long[] { 2, 3, 4 }, Take(out _));

      Arrive(-1);
      Assert.Equal(new long[] { 4 }, Take(out var replaces));
      Assert.False(replaces);
    }

    [Fact]
    public void A_changed_column_is_drawn_whole_again()
    {
      _held.UnionWith(new[] { -1, 0, 1 });
      Take(out _);

      _ground.Forget(Column);

      Assert.Equal(new long[] { 1, 2, 3, 4 }, Take(out var replaces));
      Assert.True(replaces);
    }

    [Fact]
    public void Building_pieces_are_drawn_together_with_the_first_slab_only()
    {
      var piece = Enumerable.Range(0, 1000).First(StructurePieces.IsPiece);
      _props.Add(Prop(5, 300, piece));
      _awaited.Add(1);
      Arrive(0);

      Assert.Equal(new long[] { 2, 3, 4, 5 }, Take(out _));

      Arrive(1);
      Assert.Equal(new long[] { 1 }, Take(out _));
    }

    private void Arrive(int slab)
    {
      _awaited.Remove(slab);
      _held.Add(slab);
    }

    private long[] Take(out bool replaces) => _ground
      .Take(
        Column, _props, key => key.Column.Equals(Column) && _held.Contains(key.Z),
        key => _awaited.Contains(key.Z), out replaces)
      ?.Select(entry => entry.EntityId).ToArray();

    private static ChunkStaticEntitiesSMSG.Entry Prop(long id, int elevation, int kind = 0) =>
      new() { EntityId = id, Kind = kind, Position = new Vector3I(0, elevation, 0) };
  }
}
