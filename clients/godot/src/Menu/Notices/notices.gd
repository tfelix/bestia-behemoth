class_name Notices
extends CanvasLayer
## Toasts that fade by themselves and popups that wait for an answer, over every scene, menus and game alike.
##
## Not an autoload (skill godot-scene-wiring, rung 3): callers use the static functions, and the first call adds
## Notices.tscn under the tree's root, where it outlives scene changes the way [CrashReports] does. The look and the
## timing are all in the scenes: Notices.tscn places the toasts, NoticeToast.tscn and NoticePopup.tscn lay one out,
## and Kinds/*.tres give each kind its icon, colour and show time.
##
## Nothing comes up while [SceneManager] is changing scenes: a notice raised right before a scene change, such as a
## lost connection, waits for the new scene instead of flashing over the fade. Popups show one at a time, in order.

enum Kind { INFO, SUCCESS, ERROR }

const _SCENE := "res://Menu/Notices/Notices.tscn"

@export var toast_scene: PackedScene
@export var popup_scene: PackedScene
@export var info_kind: NoticeKind
@export var success_kind: NoticeKind
@export var error_kind: NoticeKind
## The oldest toast goes once a new one would make more than this.
@export_range(1, 10) var max_toasts := 4

static var _instance: Notices = null
static var _installing := false
## Raised before the scene was in the tree.
static var _early: Array[Notice] = []

var _waiting_toasts: Array[Notice] = []
var _waiting_popups: Array[Notice] = []
var _popup: NoticePopup = null

@onready var _toasts: Container = %Toasts
@onready var _popups: Control = %Popups


static func info(text: String, title := "") -> void:
	_submit(Notice.new(Kind.INFO, title, text))


static func success(text: String, title := "") -> void:
	_submit(Notice.new(Kind.SUCCESS, title, text))


static func error(text: String, title := "") -> void:
	_submit(Notice.new(Kind.ERROR, title, text))


## A popup that stays until the player answers it. [param secondary_label] adds a second button, which answers false.
static func ask(kind: Kind, title: String, text: String, confirm_label := "NOTICE_OK", secondary_label := "") -> Notice:
	var notice := Notice.new(kind, title, text)
	notice.is_popup = true
	notice.confirm_label = confirm_label
	notice.secondary_label = secondary_label
	_submit(notice)
	return notice


## The popup that waits for an answer, or null.
static func open_question() -> NoticePopup:
	return _instance._popup if _instance != null else null


static func _submit(notice: Notice) -> void:
	if _instance != null:
		_instance._enqueue(notice)
		return

	_early.append(notice)
	if not _installing:
		_installing = true
		var root := (Engine.get_main_loop() as SceneTree).root
		root.add_child.call_deferred((load(_SCENE) as PackedScene).instantiate())


func _enter_tree() -> void:
	_instance = self


func _ready() -> void:
	for notice in _early:
		_enqueue(notice)
	_early.clear()


func _exit_tree() -> void:
	if _instance == self:
		_instance = null
		_installing = false


func _process(_delta: float) -> void:
	if SceneManager.is_changing_scene():
		return

	for notice in _waiting_toasts:
		_show_toast(notice)
	_waiting_toasts.clear()

	if _popup == null and not _waiting_popups.is_empty():
		_show_popup(_waiting_popups.pop_front())


func _enqueue(notice: Notice) -> void:
	if notice.is_popup:
		_waiting_popups.append(notice)
	else:
		_waiting_toasts.append(notice)


func _show_toast(notice: Notice) -> void:
	while _toasts.get_child_count() >= max_toasts:
		var oldest := _toasts.get_child(0)
		_toasts.remove_child(oldest)
		oldest.queue_free()

	var toast := toast_scene.instantiate() as NoticeToast
	_toasts.add_child(toast)
	toast.present(_style_of(notice.kind), notice.title, notice.text)


func _show_popup(notice: Notice) -> void:
	var style := _style_of(notice.kind)
	_popup = popup_scene.instantiate() as NoticePopup
	_popups.add_child(_popup)
	_popup.present(style, notice.title if not notice.title.is_empty() else style.default_title, notice.text,
		notice.confirm_label, notice.secondary_label)
	_popup.answered.connect(func(accepted: bool) -> void:
		_popup = null
		notice.answered.emit(accepted)
	)


func _style_of(kind: Kind) -> NoticeKind:
	match kind:
		Kind.SUCCESS:
			return success_kind
		Kind.ERROR:
			return error_kind
	return info_kind
