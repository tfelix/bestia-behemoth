class_name ZoneEndpoint
extends RefCounted
## The zone address a login names, as `host:port`. Anything else falls back to the configured address, so a
## single node and an old login server need nothing new.

var host: String
var port: int


static func parse(text: String, fallback_host: String, fallback_port: int) -> ZoneEndpoint:
	var endpoint := ZoneEndpoint.new()
	endpoint.host = fallback_host
	endpoint.port = fallback_port

	var colon := text.rfind(":")
	var named_host := text.substr(0, colon) if colon > 0 else ""
	var named_port := text.substr(colon + 1)
	if named_host != "" and named_port.is_valid_int() and int(named_port) > 0 and int(named_port) < 65536:
		endpoint.host = named_host
		endpoint.port = int(named_port)

	return endpoint
