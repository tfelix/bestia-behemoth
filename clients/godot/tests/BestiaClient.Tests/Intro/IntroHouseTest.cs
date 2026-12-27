using System.Linq;
using BestiaBehemothClient.Bnet.Message;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>The house: what the player finds in it, and the door that opens once they are ready to go out.</summary>
  public class IntroHouseTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();

    [Fact]
    public void The_house_is_sent_with_its_column_and_its_door_shut()
    {
      var house = _driver.Replies.Single(r => r.ChunkStructures?.Pos.X == IntroHouse.Column.X &&
                                              r.ChunkStructures.Pos.Y == IntroHouse.Column.Y).ChunkStructures;
      var props = _driver.IndexOf(r => r.ChunkStaticEntities?.Pos.X == IntroHouse.Column.X &&
                                       r.ChunkStaticEntities.Pos.Y == IntroHouse.Column.Y);

      Assert.Equal(IntroHouse.Column.X, house.Pos.X);
      Assert.Contains(house.Pieces, p => p.PieceId == IntroHouse.ClosedDoorId);
      // The client draws pieces into the column's prop batch, so the props have to be there first.
      Assert.True(props >= 0 && props < _driver.IndexOf(r => r.ChunkStructures == house));
    }

    /// <summary>By the client's cut-away rule: the roof is cut away inside the room and drawn from the doorstep on.</summary>
    [Fact]
    public void A_roof_covers_the_room_and_nothing_outside_it()
    {
      var house = LocalZoneDriver.Map.Structures;
      var around = IntroHouse.Footprint;

      for (var y = around.Top - 1; y <= around.Bottom + 1; y++)
      for (var x = around.Left - 1; x <= around.Right + 1; x++)
      {
        Assert.Equal(IntroHouse.Room.Contains(x, y), house.HasRoofOver(x, y, IntroMap.GroundZ));
      }
    }

    [Fact]
    public void The_master_wakes_up_inside_and_the_shut_door_keeps_them_there()
    {
      var start = IntroMaster.SpawnTile();
      Assert.True(IntroHouse.Room.Contains(start.X, start.Y));

      var path = MoveSouth(10);

      Assert.Equal(IntroHouse.Room.Bottom, path[^1].Y);
    }

    [Fact]
    public void The_chest_opens_with_a_hatchet_and_the_novice_dress_in_it()
    {
      _driver.Send(new Envelope { InteractEntity = new InteractEntityCMSG { EntityId = IntroHouse.ChestId } });

      var opened = _driver.Replies.Single(r => r.StorageOpened != null).StorageOpened;
      var chest = _driver.ComponentsOf(IntroHouse.ChestId).Last(c => c.Inventory != null).Inventory;
      Assert.Equal(IntroHouse.ChestId, opened.EntityId);
      Assert.Equal(StorageKind.Chest, opened.Kind);
      Assert.Equal(new uint[] { 120, 1234 }, chest.Items.Select(i => i.ItemId).OrderBy(id => id));
    }

    [Fact]
    public void A_click_on_the_bed_lies_down_in_it_and_a_second_one_gets_up()
    {
      ClickOnTheBed();
      Assert.Equal((AnimationKind.Lie, IntroHouse.BedId), MasterPose());

      ClickOnTheBed();
      Assert.Equal((AnimationKind.Idle, 0UL), MasterPose());
    }

    [Fact]
    public void Walking_off_gets_up_from_the_bed()
    {
      ClickOnTheBed();

      MoveSouth(2);

      Assert.Equal((AnimationKind.Idle, 0UL), MasterPose());
    }

    [Fact]
    public void The_apple_lies_in_the_house_and_eating_it_heals()
    {
      var apple = _driver.ComponentsOf(IntroHouse.AppleEntityId).ToList();
      Assert.Equal(VisualKind.Item, apple.Single(c => c.Visual != null).Visual.Kind);

      _driver.Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroHouse.AppleEntityId } });
      Assert.Contains(MasterItems(), id => id == IntroBags.Apple.ItemId);

      _driver.Send(new Envelope { UseItem = new UseItemCMSG { PlayerItemId = IntroBags.Apple.PlayerItemId } });
      Assert.DoesNotContain(MasterItems(), id => id == IntroBags.Apple.ItemId);
      Assert.Equal(IntroMaster.WakeUpHealth + 25, _driver.ComponentsOf(IntroMaster.EntityId).Last(c => c.Health != null).Health.Current);
    }

    [Fact]
    public void The_door_stays_shut_until_the_chest_is_empty_and_the_apple_eaten()
    {
      _driver.Send(new Envelope { LootItem = new LootItemCMSG { EntityId = IntroHouse.AppleEntityId } });
      _driver.Send(new Envelope { UseItem = new UseItemCMSG { PlayerItemId = IntroBags.Apple.PlayerItemId } });
      Assert.DoesNotContain(_driver.Replies, r => r.StructureDelta != null);

      _driver.EmptyTheChestAndEatTheApple();
      _driver.Run(1.0);

      var opening = _driver.Replies.Single(r => r.StructureDelta != null).StructureDelta;
      Assert.Contains(IntroHouse.ClosedDoorId, opening.Removed);
      Assert.Equal("INTRO_THOUGHT_FIND_HER", _driver.SpokenKeys.Last());
    }

    [Fact]
    public void With_the_door_open_the_master_can_walk_out()
    {
      _driver.EmptyTheChestAndEatTheApple();
      var start = IntroMaster.SpawnTile();

      var toDoor = new Vec3 { X = IntroHouse.DoorX, Y = start.Y, Z = start.Z };
      var path = MoveFrom(start, toDoor, IntroHouse.Room.Bottom + 3);

      Assert.Equal(IntroHouse.Room.Bottom + 3, path[^1].Y);
    }

    [Fact]
    public void The_hatchet_goes_in_the_right_hand_and_shows_as_worn()
    {
      _driver.EmptyTheChestAndEatTheApple();

      _driver.Send(new Envelope { EquipItem = new EquipItemCMSG { PlayerItemId = IntroBags.StoneHatchet.PlayerItemId, Slot = IntroBags.ArmorSlot } });
      Assert.DoesNotContain(_driver.ComponentsOf(IntroMaster.EntityId), c => c.WornGear != null);

      _driver.Send(new Envelope { EquipItem = new EquipItemCMSG { PlayerItemId = IntroBags.StoneHatchet.PlayerItemId, Slot = IntroBags.RightHandSlot } });

      var components = _driver.ComponentsOf(IntroMaster.EntityId).ToList();
      var equipped = components.Last(c => c.Equipment != null).Equipment.Items.Single();
      Assert.Equal(IntroBags.RightHandSlot, equipped.Slot);
      Assert.Equal(IntroBags.StoneHatchet.ItemId, components.Last(c => c.WornGear != null).WornGear.Items.Single().ItemId);
      Assert.True(components.Last(c => c.Inventory != null).Inventory.Items.Single(i => i.ItemId == 120).Equipped);
    }

    private void ClickOnTheBed() =>
      _driver.Send(new Envelope { InteractEntity = new InteractEntityCMSG { EntityId = IntroHouse.BedId } });

    private (AnimationKind Kind, ulong OnEntityId) MasterPose()
    {
      var pose = _driver.ComponentsOf(IntroMaster.EntityId).Last(c => c.Animation != null).Animation;
      return (pose.Kind, pose.OnEntityId);
    }

    private uint[] MasterItems() => _driver.ComponentsOf(IntroMaster.EntityId).Last(c => c.Inventory != null)
      .Inventory.Items.Select(i => i.ItemId).ToArray();

    private System.Collections.Generic.List<Vec3> MoveSouth(int steps)
    {
      var start = IntroMaster.SpawnTile();
      return MoveFrom(start, start, start.Y + steps);
    }

    /// <summary>West or east along the row to <paramref name="turn"/>, then south to <paramref name="toY"/>.</summary>
    private System.Collections.Generic.List<Vec3> MoveFrom(Vec3 start, Vec3 turn, long toY)
    {
      var leg = new System.Collections.Generic.List<Vec3>();
      for (var x = start.X; x != turn.X; x += System.Math.Sign(turn.X - start.X))
      {
        leg.Add(new Vec3 { X = x + System.Math.Sign(turn.X - start.X), Y = start.Y, Z = start.Z });
      }

      for (var y = start.Y + 1; y <= toY; y++)
      {
        leg.Add(new Vec3 { X = turn.X, Y = y, Z = start.Z });
      }

      var move = new MoveEntity { EntityId = IntroMaster.EntityId, FirstLeg = DeltaPathConvert.Encode(leg) };
      move.Waypoints.Add(leg[^1]);
      var before = _driver.Replies.Count;
      _driver.Send(new Envelope { MoveEntity = move });
      _driver.Zone.Tick(0.05);

      var path = _driver.Replies.Skip(before).Where(r => r.StateBatch != null)
        .SelectMany(r => r.StateBatch.Updates.SelectMany(u => u.Components))
        .Last(c => c.Path != null).Path;
      return DeltaPathConvert.Decode(path.Path);
    }
  }
}
