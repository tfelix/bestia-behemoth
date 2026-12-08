class_name NoticeKind
extends Resource
## How one kind of notice looks and how long its toast stays: info, success, error. Edited in Kinds/*.tres.

@export var icon: Texture2D
## The icon, the toast's edge stripe and the popup's title line take this colour.
@export var accent := Color.WHITE
## Used when a notice is raised without a title of its own.
@export var default_title := ""
## How long a toast of this kind stays before it fades. Popups stay until they are answered.
@export_range(1.0, 30.0, 0.5, "suffix:s") var show_seconds := 4.0
