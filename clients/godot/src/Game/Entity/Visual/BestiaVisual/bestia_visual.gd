class_name BestiaVisual extends Visual

## Loaded when the first light is worn, not preloaded: this script is in a load cycle (BestiaDB ->
## BestiaResource -> BestiaVisual.tscn -> here), and a preload inside it came back as an empty scene.
const _CARRIED_LIGHT_PATH := "res://Game/Entity/Visual/MasterVisual/CarriedLight/CarriedLight.tscn"

const _IDLE_ANIM = "Idle"
const _APPEAR_ANIM = "appear"
## The server's poses that are not emotes, as this placeholder's clips. Emotes say their own clips in [EmoteDB].
const _POSTURE_CLIPS = {"SLEEP": "Sleep"}
## The hover name of a species that attacks on sight.
const _AGGRESSIVE_NAME_COLOUR := Color(1.0, 0.36, 0.32)
## How long the rest of a body that came apart stays, for the numbers of the blow still to come.
const _COME_APART_SECONDS := 1.5

## Off for a scene with its own authored body, which a species' placeholder look must not replace.
@export var draws_placeholder := true
## What scales and fades as the creature. A placeholder hangs its [member model] below it; a townsperson's
## capsule is the body itself.
@export var body: Node3D
@export var model: MeshInstance3D
## Takes the clicks and hovers; switched off while the body vanishes. Its shape is the scene's 1 m sphere for
## every placeholder, whatever shape the species draws: it only catches the mouse ray, so a sphere about the
## body's size aims as well as an exact outline, and costs nothing to build or to test.
@export var pick_area: Area3D
## The level under the name, smaller and muted, so the name reads first. A child of the name tag, so it shows
## and hides with it. A townsperson's scene leaves it out: somebody to talk to, whose level would only read as
## how hard they are to fight.
@export var level_line: Label3D
## Plays the poses. Empty for a body whose poses are in the scene's own player, beside the fades.
@export var clip_player: AnimationPlayer

## How far the body is faded out, 0 to 1. The appear and death clips animate this rather than a material,
## so a body made of several meshes fades as one and a species' colour is never overwritten.
var body_fade := 0.0:
	set(value):
		body_fade = value
		_write_to_body(&"fx_dissolve", value)

## A colour laid over the body, alpha is how much. The death clip darkens the body with it.
var body_tint := Color(1, 1, 1, 0):
	set(value):
		body_tint = value
		_write_to_body(&"fx_tint", value)

var _bestia_id: int = 0
## Who hurt this body last. If that kills it violently, it flies away from there.
var _struck_by: int = 0
var _bestia_entity_id: int = 0
var _species_name: String = ""
## An individual's name, which wins over the species when there is one: a townsperson's, or the name a
## master gave their bestia. A wild wolf is a Wolf.
var _display_name: String = ""
## Whose bestia it is, empty for a wild one.
var _owner_name: String = ""
## 0 until the server sends it, and the tag then leaves it out.
var _level: int = 0
## Whether the species hunts on sight, from the bestia DB. Its name shows red, unless it is the player's own.
var _aggressive: bool = false
var _guild_line: String = ""
var _emblem_hash: String = ""
var _emblem: NameTagEmblem = null
var _faction: int = OrderBadgeLine.NONE
var _order_line: Label3D
var _hovered: bool = false
## The emote this body is showing, so IDLE can play its way out of it rather than snap.
var _emote_clips: EmoteClips = null
var _selected: bool = false
## Made on the first light worn, then kept and only switched, as on [MasterVisual].
var _carried_light: CarriedLight = null
## A Luminance enchantment's light, made on the first one worn.
var _glow: LuminanceGlow = null

@onready var _name_tag = $NameTag
@onready var _anim_player = $AnimationPlayer as AnimationPlayer
@onready var _health_bar: HealthBar = $HealthBar
@onready var _damage_tag_anchor: Node3D = $DamageTagAnchor


func _ready() -> void:
	if clip_player == null:
		clip_player = _anim_player
	_apply_name_tag()
	_anim_player.play(_APPEAR_ANIM)


func setup_visual(msg: VisualComponentSMSG) -> void:
	_bestia_entity_id = msg.EntityId
	_bestia_id = msg.VisualId

	var bestia_resource := BestiaDB.get_instance().get_bestia(_bestia_id)
	if bestia_resource != null and not bestia_resource.name_key.is_empty():
		_species_name = tr(bestia_resource.name_key)
	_aggressive = bestia_resource != null and bestia_resource.is_hostile()
	apply_placeholder(bestia_resource)
	_apply_name_tag()


## Draws the body in [param species]' placeholder look. The compendium and the profile portrait call this
## too, so a species looks the same everywhere. Call it once, before the visual enters the tree.
func apply_placeholder(species: BestiaResource) -> void:
	if not draws_placeholder or species == null:
		return

	var material: ShaderMaterial = (model.mesh as PrimitiveMesh).material
	material.set_shader_parameter("albedo_colour", species.placeholder_colour)
	material.set_shader_parameter("emission_colour", species.placeholder_colour)
	material.set_shader_parameter("emission_energy", species.placeholder_glow)

	if species.placeholder_shape != BestiaResource.PlaceholderShape.SPHERE:
		var mesh := _placeholder_mesh(species.placeholder_shape)
		mesh.material = material
		model.mesh = mesh
		# Standing up, a ring reads as a ring and touches the ground like the sphere does.
		if species.placeholder_shape == BestiaResource.PlaceholderShape.TORUS:
			model.rotation_degrees.x = 90.0
		# Lying down, so it can be 1 m thick without growing taller than the sphere.
		if species.placeholder_shape == BestiaResource.PlaceholderShape.CAPSULE:
			model.rotation_degrees.z = 90.0

	_scale_body(species.placeholder_scale)


## Each shape as tall as the 1 m sphere, so it stands on the ground the same way, and at least 1 m across,
## so even the smallest species covers a whole tile and is easy to see and click.
func _placeholder_mesh(shape: BestiaResource.PlaceholderShape) -> PrimitiveMesh:
	match shape:
		BestiaResource.PlaceholderShape.CAPSULE:
			var capsule := CapsuleMesh.new()
			capsule.radius = 0.5
			capsule.height = 1.6
			return capsule
		BestiaResource.PlaceholderShape.BOX:
			var box := BoxMesh.new()
			box.size = Vector3(1.0, 1.0, 1.0)
			return box
		BestiaResource.PlaceholderShape.CYLINDER:
			var cylinder := CylinderMesh.new()
			cylinder.top_radius = 0.5
			cylinder.bottom_radius = 0.5
			cylinder.height = 1.0
			return cylinder
		BestiaResource.PlaceholderShape.PRISM:
			var prism := PrismMesh.new()
			prism.size = Vector3(1.0, 1.0, 1.0)
			return prism
		BestiaResource.PlaceholderShape.TORUS:
			var torus := TorusMesh.new()
			torus.inner_radius = 0.22
			torus.outer_radius = 0.5
			return torus
	return SphereMesh.new()


## The Idle and Sleep clips animate Model:scale, so the size goes on its parent. What sits above the body
## moves up with it, so a big species does not swallow its name tag.
func _scale_body(factor: float) -> void:
	body.scale = Vector3.ONE * factor
	for anchor: Node3D in [$NameTag, $DamageTagAnchor, $LightAnchor]:
		anchor.position *= factor


func ground_radius() -> float:
	return 0.5 * body.scale.x if body != null else super()


func _write_to_body(knob: StringName, value: Variant) -> void:
	if body == null:
		return
	if body is GeometryInstance3D:
		(body as GeometryInstance3D).set_instance_shader_parameter(knob, value)
	for mesh: GeometryInstance3D in body.find_children("*", "GeometryInstance3D", true, false):
		mesh.set_instance_shader_parameter(knob, value)


func set_display_name(display_name: String) -> void:
	_display_name = display_name
	_apply_name_tag()


## A player bestia's own name, empty for its species', and its owner, who shows on the line under it.
func set_bestia_tag(tag: BestiaTagComponentSMSG) -> void:
	_display_name = tag.Name
	_owner_name = tag.OwnerName
	_apply_name_tag()


## [Entity] calls setup_visual before the visual is in the tree, so the @onready children are still null
## there. The name is kept and written again from here, which is the first moment $NameTag exists.
func set_guild_tag(tag: GuildTagComponentSMSG) -> void:
	_guild_line = GuildTagLine.of(tag)
	_emblem_hash = tag.EmblemHash if tag != null else ""
	_apply_name_tag()


func set_faction(faction: int) -> void:
	_faction = faction
	_apply_name_tag()


func set_level(level: int) -> void:
	_level = level
	_apply_name_tag()


func _apply_name_tag() -> void:
	if _name_tag == null:
		return
	var bestia_name := _display_name if not _display_name.is_empty() else _species_name
	if not _owner_name.is_empty():
		bestia_name = "%s\n%s" % [bestia_name, tr("NAME_TAG_OWNER") % _owner_name]
	_name_tag.text = GuildTagLine.under(bestia_name, _guild_line)
	_emblem = GuildTagLine.show_emblem(_name_tag, _emblem, _emblem_hash)
	_order_line = OrderBadgeLine.show_above(_name_tag, _order_line, _faction)
	_tint_name_tag()
	_apply_level_line()


## Placed in the tag's own pixels, as the emblem is, so it stays right under the name at any camera distance.
## Both labels centre on the same point, so it is pushed down by half of each: past the name's lines, then its
## own half.
func _apply_level_line() -> void:
	if level_line == null:
		return
	level_line.visible = _level > 0
	if not level_line.visible:
		return

	level_line.text = tr("NAME_TAG_LEVEL") % _level
	var name_font: Font = _name_tag.font if _name_tag.font != null else ThemeDB.fallback_font
	var level_font: Font = level_line.font if level_line.font != null else ThemeDB.fallback_font
	var name_height: float = _name_tag.text.split("\n").size() * name_font.get_height(_name_tag.font_size)
	var level_height: float = level_font.get_height(level_line.font_size)
	level_line.offset = Vector2(0, -(name_height + level_height) / 2.0)


## Red for a species that attacks on sight, so a player can tell a wolf from a rat before walking up to it.
## Asked again on every hover, because which entities are the player's own can be learnt after the tag was
## written - and a tamed wolf is no threat.
func _tint_name_tag() -> void:
	var entities := EntityManager.get_instance()
	var owned := entities != null and entities.is_owned_entity_id(_bestia_entity_id)
	_name_tag.modulate = _AGGRESSIVE_NAME_COLOUR if _aggressive and not owned else Color.WHITE


## An owned bestia wears gear too, but this placeholder draws none of it yet, only the light it carries.
## Wild ones never send worn gear, so for them this is never called.
func update_worn_gear(msg: WornGearComponentSMSG) -> void:
	var light: ItemResource = null
	_glow = LuminanceGlow.shown_on(self, _glow, msg.GlowMetres)
	for item_id in msg.ItemIds:
		var item := ItemDB.get_instance().get_item(item_id)
		if item != null and EquipmentSlot.from_item_value(item.equip_slot) == EquipmentSlot.Slot.LIGHT_SOURCE:
			light = item

	if _carried_light == null:
		if light == null:
			return
		_carried_light = (load(_CARRIED_LIGHT_PATH) as PackedScene).instantiate()
		add_child(_carried_light)
		# Looked up here, not @onready: an entity can seed its visual before either is in the tree.
		_carried_light.follow($LightAnchor)
	_carried_light.show_light(light, msg.LightLit)


func show_damage(msg: DamageEntitySMSG) -> void:
	_struck_by = msg.SourceEntityId
	var layer := DamageTagLayer.get_instance()
	if layer != null:
		layer.show_damage_over(msg, _damage_tag_anchor)


func update_health(msg: HealthComponentSMSG) -> void:
	_health_bar.update_health(msg)


func update_mana(msg: ManaComponentSMSG) -> void:
	_health_bar.update_mana(msg)


func enter_combat() -> void:
	_health_bar.enter_combat()


func update_casting(msg: CastingComponentSMSG) -> void:
	_make_cast_bar().update_casting(msg)


func predict_cast(seconds: float) -> void:
	_make_cast_bar().predict_cast(seconds)


func finish_casting() -> void:
	if _cast_bar != null:
		_cast_bar.finish_casting()


func interrupt_casting() -> void:
	if _cast_bar != null:
		_cast_bar.interrupt_casting()


func clear_casting() -> void:
	if _cast_bar != null:
		_cast_bar.clear_casting()


func update_animation(msg: AnimationComponentSMSG) -> void:
	var emote := EmoteDB.get_instance().get_emote(msg.Kind)
	var clips := emote.clips_for(self) if emote != null else null
	if clips != null:
		_start_emote(clips)
		return

	if _emote_clips != null:
		_emote_clips.end_on(clip_player, _IDLE_ANIM)
		_emote_clips = null
		return

	_play_clip(_POSTURE_CLIPS.get(msg.Kind, _IDLE_ANIM))


func _start_emote(clips: EmoteClips) -> void:
	_emote_clips = clips
	# Like _play_clip, the fade-in is let finish: a body that comes into view mid-emote takes it up after.
	if clip_player.current_animation == _APPEAR_ANIM and clip_player.is_playing():
		clip_player.clear_queue()
		clip_player.queue(clips.enter)
		if not clips.loop.is_empty():
			clip_player.queue(clips.loop)
		return
	clips.start_on(clip_player)


## [Entity] drives walk and idle off its own movement state instead of waiting for the server, and says so
## in the server's uppercase kinds. This placeholder has no walk clip, so WALK lands on Idle by the same
## fallback as any other kind it cannot play.
func update_animation_from_client(animation_name: String) -> void:
	# The heuristic only speaks once no pose is asserted, so whatever emote was showing is over.
	_emote_clips = null
	if animation_name.to_upper() == "WALK":
		_play_clip("Walk")
	else:
		_play_clip(_IDLE_ANIM)


func _play_clip(kind: String) -> void:
	# The server's vocabulary is wider than any one visual's clip set - this placeholder has no Walk - so an
	# unknown kind falls back to Idle rather than leaving whatever was playing to run on. Without that a
	# creature that fell asleep and then got up and walked away would keep playing its sleep loop the whole
	# way, because nothing else would ever interrupt it.
	var clip := kind if clip_player.has_animation(kind) else _IDLE_ANIM
	if clip_player.current_animation == clip:
		return

	# Don't cut the fade-in short. An entity's first component sync lands within a frame or two of it being
	# spawned, which is well inside the appear animation, so playing over it would mean nothing ever faded in.
	if clip_player.current_animation == _APPEAR_ANIM and clip_player.is_playing():
		clip_player.clear_queue()
		clip_player.queue(clip)
		return

	clip_player.play(clip, -1, _pace_of(clip))


## How fast [param clip] plays, 1 as it was authored.
func _pace_of(_clip: StringName) -> float:
	return 1.0


## An owned bestia that dies keeps its body, so unlike [method vanish] this plays the death clip and
## simply lets it end - AnimationPlayer holds the final pose, which is the creature on the ground.
## Wild mobs never get here: they are destroyed on death and take the vanish path instead.
func set_dead(dead: bool) -> void:
	_anim_player.clear_queue()
	_emote_clips = null

	if dead:
		_anim_player.play("death")
	else:
		_anim_player.play(_IDLE_ANIM)


func vanish(msg: VanishEntitySMSG) -> void:
	_health_bar.visible = false
	clear_casting()
	_name_tag.visible = false
	# Freed at once, with no send-off to await: an entity that merely left the view can be back inside the
	# second - it only takes pacing a chunk boundary - and EntityManager has already dropped the id, so a
	# node still fading out while the entity returns leaves two of it on screen.
	if msg.IsOutOfSight():
		get_parent().queue_free()
		return

	# Clicks pass through to the loot or the ground behind the body for as long as it takes to go.
	pick_area.input_ray_pickable = false
	var mouse := MouseManager.get_instance()
	if mouse != null:
		mouse.release(self)

	if msg.IsViolent() and _come_apart():
		await get_tree().create_timer(_COME_APART_SECONDS).timeout
		get_parent().queue_free()
		return

	if msg.IsDead():
		_anim_player.play("death")
	else:
		_anim_player.play_backwards(_APPEAR_ANIM)

	await _anim_player.animation_finished
	get_parent().queue_free()


## Whether the body flew to pieces. A species may never do so, and outside the world nothing draws it.
func _come_apart() -> bool:
	var gore := get_tree().get_first_node_in_group(&"gore_layer") as GoreLayer
	var species := BestiaDB.get_instance().get_bestia(_bestia_id)
	return (
		gore != null
		and species != null
		and gore.Burst(body, species.gore, species.gore_colour, _away_from_striker())
	)


## Flat, or zero when the striker is not in sight.
func _away_from_striker() -> Vector3:
	var entities := EntityManager.get_instance()
	var striker := entities.get_entity(_struck_by) if entities != null else null
	if striker == null:
		return Vector3.ZERO
	return ((global_position - striker.global_position) * Vector3(1, 0, 1)).normalized()


func get_bestia_entity_id() -> int:
	return _bestia_entity_id


func set_selected(selected: bool) -> void:
	_selected = selected
	_name_tag.visible = _selected or _hovered


func set_pickable(pickable: bool) -> void:
	if pick_area != null:
		pick_area.input_ray_pickable = pickable


func _on_area_3d_input_event(_camera: Node, event: InputEvent, event_position: Vector3, _normal: Vector3, _shape_idx: int) -> void:
	if not MouseManager.is_click_event(event):
		return

	MouseManager.get_instance().object_clicked(self, event, event_position)


func _on_area_3d_mouse_entered() -> void:
	_hovered = true
	_tint_name_tag()
	_name_tag.visible = true
	MouseManager.get_instance().on_object_hover(self, true)


func _on_area_3d_mouse_exited() -> void:
	_hovered = false
	_name_tag.visible = _selected
	MouseManager.get_instance().on_object_hover(self, false)
