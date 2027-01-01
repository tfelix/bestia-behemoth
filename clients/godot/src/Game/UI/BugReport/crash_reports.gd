class_name CrashReports extends Node
## Sends crash reports without asking: unhandled C# exceptions, Godot errors, and a previous session that ended
## without shutting down. Players can turn it off in Settings; the first start says so. Off on every server but the
## official one, see [BugReportUpload].
##
## Lives under the tree's root from the main menu on, not in one scene: errors happen in every scene, and the
## queue can only be sent once a later screen has a ticket. Reports wait as files in [constant QUEUE_DIR] until
## then, also across restarts.

const QUEUE_DIR := "user://crash_reports"
const SESSION_MARKER := QUEUE_DIR + "/session.lock"
const LOG_DIR := "user://logs"
const MAX_PER_SESSION := 10
const RETRY_SECONDS := 60.0
const _CRASH_HOOKS := "res://Game/UI/BugReport/CrashHooks.cs"
const _NOTICE := preload("res://Game/UI/BugReport/CrashReportNotice.tscn")

static var _installed := false

var _logger := CrashLogger.new()
var _hooks: RefCounted = load(_CRASH_HOOKS).new()
## What [method _apply_enabled] last set up; the player may change a setting at any time.
var _enabled := false
var _upload := BugReportUpload.new()
var _seen_signatures := {}
## The reports waiting in [constant QUEUE_DIR], oldest first. The folder is only listed at the start.
var _queued_paths: Array[String] = []
var _queued_this_session := 0
var _sending_path := ""
var _next_send_at := 0.0


## Called by every visit to the main menu; only the first one installs.
static func install(tree: SceneTree) -> void:
	if _installed:
		return
	_installed = true
	tree.root.add_child.call_deferred(CrashReports.new())


func _ready() -> void:
	DirAccess.make_dir_recursive_absolute(QUEUE_DIR)
	_queued_paths = _reports_on_disk()
	if FileAccess.file_exists(SESSION_MARKER):
		_queue_unclean_exit()

	OS.add_logger(_logger)
	_hooks.Install(ProjectSettings.globalize_path(QUEUE_DIR), SettingsManager.VERSION)
	_apply_enabled(_is_enabled())
	add_child(_upload)
	_upload.finished.connect(_on_sent)
	_show_notice_once.call_deferred()


## Only a shutdown that gets this far removes the marker, so a crashed session leaves it behind.
func _exit_tree() -> void:
	OS.remove_logger(_logger)
	DirAccess.remove_absolute(SESSION_MARKER)


func _process(_delta: float) -> void:
	if _is_enabled() != _enabled:
		_apply_enabled(not _enabled)
	for error: Dictionary in _logger.take():
		_queue(error.signature, error.text)
	for file_name: String in _hooks.TakeWritten():
		_queued_paths.append(QUEUE_DIR + "/" + file_name)
	_send_next()


func _is_enabled() -> bool:
	return SettingsManager.get_instance().send_crash_reports and LoginServer.is_official()


## While off, nothing is written down that a later start could send: no exception, and no marker of this session.
func _apply_enabled(enabled: bool) -> void:
	_enabled = enabled
	_hooks.SetEnabled(enabled)
	if enabled:
		FileAccess.open(SESSION_MARKER, FileAccess.WRITE).store_string(Time.get_datetime_string_from_system())
	elif FileAccess.file_exists(SESSION_MARKER):
		DirAccess.remove_absolute(SESSION_MARKER)


## Kept with the context of now, which for an error just logged is the moment it happened.
func _queue(signature: String, text: String) -> void:
	if not _is_enabled() or _queued_this_session >= MAX_PER_SESSION or _seen_signatures.has(signature):
		return
	_seen_signatures[signature] = true
	_queued_this_session += 1

	_write_report({
		"signature": signature,
		"text": text,
		"clientVersion": SettingsManager.VERSION,
		"masterId": BugReportContext.master_id(),
		"context": JSON.stringify(BugReportContext.collect(get_viewport()), "  "),
		"log": BugReportContext.log_tail(),
	})


## The previous session left its marker. If the C# hooks wrote down why, that report gets the session's log, which
## is complete only now; otherwise all there is to go on is the log.
func _queue_unclean_exit() -> void:
	var previous_log := BugReportContext.tail_of_file(_previous_log_path())
	for path in _queued_paths:
		var report = JSON.parse_string(FileAccess.get_file_as_string(path))
		if report is Dictionary and report.get("fatal", false) and not report.has("log"):
			report["log"] = previous_log
			FileAccess.open(path, FileAccess.WRITE).store_string(JSON.stringify(report))
			return

	if not _is_enabled():
		return
	var last_error := _last_error_line(previous_log)
	_write_report({
		"signature": ("unclean-exit|" + RegEx.create_from_string("\\d+").sub(last_error, "#", true)).sha256_text(),
		"text": "The previous session ended without shutting down.\nLast error in its log: %s" % last_error,
		"clientVersion": SettingsManager.VERSION,
		"log": previous_log,
	})


## Godot renames the last session's godot.log when this one starts; the newest renamed file is it.
func _previous_log_path() -> String:
	var rotated := Array(DirAccess.get_files_at(LOG_DIR)).filter(
		func(file: String) -> bool: return file.begins_with("godot") and file != "godot.log")
	rotated.sort()
	return LOG_DIR + "/" + rotated.back() if not rotated.is_empty() else ""


func _last_error_line(log_text: String) -> String:
	var lines := log_text.split("\n")
	for i in range(lines.size() - 1, -1, -1):
		var line := lines[i]
		if line.contains("ERROR") or line.contains("Exception") or line.contains("crashed"):
			return line.strip_edges()
	return "none"


func _write_report(report: Dictionary) -> void:
	var file_name := "%d-%s.json" % [int(Time.get_unix_time_from_system() * 1000), str(report.signature).left(12)]
	var path := QUEUE_DIR + "/" + file_name
	FileAccess.open(path, FileAccess.WRITE).store_string(JSON.stringify(report))
	_queued_paths.append(path)


func _reports_on_disk() -> Array[String]:
	var paths: Array[String] = []
	for file in DirAccess.get_files_at(QUEUE_DIR):
		if file.ends_with(".json"):
			paths.append(QUEUE_DIR + "/" + file)
	paths.sort()
	return paths


func _remove_report(path: String) -> void:
	DirAccess.remove_absolute(path)
	_queued_paths.erase(path)


## One report at a time, oldest first; while reports are off, the queue is dropped.
func _send_next() -> void:
	if _sending_path != "" or Time.get_ticks_msec() / 1000.0 < _next_send_at:
		return
	if _queued_paths.is_empty():
		return
	if not _is_enabled():
		for path: String in _queued_paths:
			DirAccess.remove_absolute(path)
		_queued_paths.clear()
		return
	if ConnectionManager.http_ticket() == "" or _upload.is_busy():
		return

	var path: String = _queued_paths[0]
	# Another client on this machine shares the folder and may have sent it.
	if not FileAccess.file_exists(path):
		_queued_paths.erase(path)
		return
	var report = JSON.parse_string(FileAccess.get_file_as_string(path))
	if not (report is Dictionary) or not report.has("signature"):
		_remove_report(path)
		return

	var fields := {
		"text": BugReportScrubber.scrub(str(report.get("text", "crash"))),
		"kind": "crash",
		"signature": report.signature,
		"clientVersion": report.get("clientVersion", SettingsManager.VERSION),
	}
	if int(report.get("masterId", 0)) > 0:
		fields["masterId"] = int(report.masterId)
	var files := {
		"context": BugReportScrubber.scrub(str(report.get("context", ""))).to_utf8_buffer(),
		"log": BugReportScrubber.scrub(str(report.get("log", ""))).to_utf8_buffer(),
	}
	if _upload.send(fields, files):
		_sending_path = path


func _on_sent(accepted: bool, status: int) -> void:
	# A report the server refuses as malformed or too large would be refused forever.
	if accepted or status == 400 or status == 413:
		_remove_report(_sending_path)
	else:
		_next_send_at = Time.get_ticks_msec() / 1000.0 + RETRY_SECONDS
	_sending_path = ""


func _show_notice_once() -> void:
	var settings := SettingsManager.get_instance()
	if settings.crash_report_notice_shown or not LoginServer.is_official():
		return
	settings.crash_report_notice_shown = true
	SettingsManager.save()

	var notice: CrashReportNotice = _NOTICE.instantiate()
	notice.answered.connect(func(keep_sending: bool) -> void:
		if not keep_sending:
			settings.send_crash_reports = false
			SettingsManager.save()
	)
	add_child(notice)
