using System;
using System.Collections.Generic;
using BestiaBehemothClient.Game.World;
using BestiaBehemothClient.Game.World.Mesh;
using Protocol;
using L = BestiaBehemothClient.Intro.IntroLayout;

namespace BestiaBehemothClient.Intro
{
  /// <summary>
  /// An unseen wall across each closed story gate, built from the pieces a player builds with. The client walks against
  /// it by its own rules, so its walk prediction stops where the zone stops the master, but draws nothing there: the
  /// master's own thought says why the way is closed.
  /// </summary>
  /// <remarks>
  /// The master comes to both gates from the home, which lies east of the one and south of the other. So each wall
  /// stands on the border a step from that side onto the gate crosses.
  /// </remarks>
  public static class IntroGateWalls
  {
    private const ulong FirstPieceId = IntroHouse.ChestId + 300;
    private const ulong PieceIdsPerGate = 100;
    private const int PieceLength = 2;

    public readonly record struct Placed(ChunkKey Column, StructurePiece Piece);

    /// <summary>
    /// The wall pieces across a gate, each with the column it stands in. None where both of its tiles are cliff: there
    /// it would only stand inside the rock.
    /// </summary>
    public static IEnumerable<Placed> Of(IntroGate gate, int groundZ)
    {
      var id = FirstPieceId + (ulong)Array.IndexOf(IntroStory.Gates, gate) * PieceIdsPerGate;
      var tiles = gate.Tiles;
      var runsSouth = tiles.Left == tiles.Right;

      if (runsSouth)
      {
        // Unturned, a wall stands on the east border of its tile.
        for (var y = tiles.Top; y <= tiles.Bottom; y += PieceLength)
        {
          if (L.IsOpen(tiles.Left, y) || L.IsOpen(tiles.Left, y + 1))
          {
            yield return Wall(id, tiles.Left, y, groundZ, turns: 0);
          }

          id++;
        }
      }
      else
      {
        // Turned once, a wall stands on the north border of its tile: the row south of the gate's.
        for (var x = tiles.Left; x <= tiles.Right; x += PieceLength)
        {
          if (L.IsOpen(x, tiles.Top) || L.IsOpen(x + 1, tiles.Top))
          {
            yield return Wall(id, x, tiles.Top + 1, groundZ, turns: 1);
          }

          id++;
        }
      }
    }

    /// <summary>A piece's bottom sits in the first air voxel above the ground, as the house's do.</summary>
    private static Placed Wall(ulong id, int x, int y, int groundZ, uint turns)
    {
      var column = new ChunkKey(x / WorldLayout.ChunkSize, y / WorldLayout.ChunkSize, 0);

      return new Placed(column, new StructurePiece
      {
        PieceId = id,
        Kind = (uint)StructurePieces.Wall,
        LocalX = (uint)(x - column.X * WorldLayout.ChunkSize),
        LocalY = (uint)(y - column.Y * WorldLayout.ChunkSize),
        Z = groundZ,
        Turns = turns,
        Unseen = true
      });
    }
  }
}
