using System.Linq;
using BestiaBehemothClient.Intro;
using Protocol;
using Xunit;

namespace BestiaBehemothClient.Tests.Intro
{
  /// <summary>Chopping firewood: a tree falls to the hatchet, leaves its stump and drops logs to pick up.</summary>
  public class IntroForestTest
  {
    private readonly LocalZoneDriver _driver = new LocalZoneDriver().EnterWorld().RequestAnnouncedChunks().WakeUp();
    private readonly ulong _tree = LocalZoneDriver.Map.HintTreeId;

    [Fact]
    public void Without_the_hatchet_in_hand_the_master_only_thinks_of_it()
    {
      Chop(_tree);
      _driver.Run(3.0);

      Assert.Contains("INTRO_THOUGHT_HATCHET_FIRST", _driver.SpokenKeys);
      Assert.Empty(_driver.ComponentsOf(_tree));
      Assert.DoesNotContain(_driver.Replies, r => r.DamageEntity != null);
    }

    [Fact]
    public void Four_swings_of_the_hatchet_fell_a_tree_into_a_stump_and_logs()
    {
      TakeTheHatchetInHand();

      Chop(_tree);
      _driver.Run(IntroWoodcutter.TreeHealth / IntroWoodcutter.HatchetDamage * IntroWoodcutter.SwingSeconds);

      var swings = _driver.Replies.Where(r => r.DamageEntity != null).Select(r => r.DamageEntity).ToList();
      Assert.Equal(4, swings.Count);
      Assert.All(swings, s => Assert.Equal((_tree, DamageType.Normal), (s.EntityId, s.Type)));

      var column = _driver.Replies.Last(r => r.ChunkStaticEntities != null).ChunkStaticEntities;
      Assert.DoesNotContain(column.Entries, e => e.EntityId == _tree);
      Assert.Contains(column.Entries, e => e.Growth == GrowthStage.Stump && e.Kind == IntroProps.TreeKind);

      var logs = Enumerable.Range(0, 3).Select(i => LocalZone.FirstLogEntityId + (ulong)i)
        .Select(id => _driver.ComponentsOf(id).Single(c => c.Visual != null).Visual).ToList();
      Assert.All(logs, visual => Assert.Equal(IntroBags.Log.ItemId, (uint)visual.Id));
    }

    [Fact]
    public void Walking_away_stops_the_chopping()
    {
      TakeTheHatchetInHand();

      Chop(_tree);
      _driver.Run(0.6);
      _driver.Send(new Envelope { MoveEntity = new MoveEntity { EntityId = IntroMaster.EntityId } });
      _driver.Run(3.0);

      Assert.Single(_driver.Replies, r => r.DamageEntity != null);
    }

    [Fact]
    public void Two_logs_in_the_bag_are_enough_firewood()
    {
      TakeTheHatchetInHand();
      Chop(_tree);
      _driver.Run(4.0);

      PickUp(LocalZone.FirstLogEntityId);
      Assert.False(_driver.Zone.Story.FirewoodGathered);

      PickUp(LocalZone.FirstLogEntityId + 1);
      var logs = _driver.ComponentsOf(IntroMaster.EntityId).Last(c => c.Inventory != null)
        .Inventory.Items.Single(i => i.ItemId == IntroBags.Log.ItemId);
      Assert.Equal(2u, logs.Amount);
      Assert.True(_driver.Zone.Story.FirewoodGathered);
    }

    private void TakeTheHatchetInHand()
    {
      _driver.EmptyTheChestAndEatTheApple();
      _driver.Send(new Envelope
      {
        EquipItem = new EquipItemCMSG { PlayerItemId = IntroBags.StoneHatchet.PlayerItemId, Slot = IntroBags.RightHandSlot }
      });
    }

    private void Chop(ulong treeId) => _driver.Send(new Envelope { AttackEntity = new AttackEntityCMSG { EntityId = treeId } });

    private void PickUp(ulong itemEntityId) => _driver.Send(new Envelope { LootItem = new LootItemCMSG { EntityId = itemEntityId } });
  }
}
