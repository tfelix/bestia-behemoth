class_name LoginServer
## The login server in the settings, and what follows from it. A player who enters another one needs to enter
## nothing else: it names its zone and its api-server, and what it does not name is looked for at its own address,
## never at the servers this client was built for.


## Whether this is the server the client was built for. Only there may bug and crash reports be sent, because only
## there do they reach the developers.
static func is_official() -> bool:
	return _normalised(_url()) == _normalised(SettingsManager.shipped().login_server_url)


## The api-server to ask, given the one the login server [param named], or an empty text if it named none.
static func api_url(named: String) -> String:
	if not named.is_empty():
		return named.trim_suffix("/")
	return SettingsManager.get_instance().api_server_url if is_official() else _normalised(_url())


## The host to look for the zone on when the login server names no zone.
static func fallback_zone_host() -> String:
	if is_official():
		return SettingsManager.get_instance().game_server_host
	return _normalised(_url()).get_slice("://", 1).get_slice("/", 0).get_slice(":", 0)


## Names the directory of what is cached from this server, so that two servers never mix.
static func cache_key() -> String:
	return _normalised(_url()).sha256_text().left(16)


static func _url() -> String:
	return SettingsManager.get_instance().login_server_url


static func _normalised(url: String) -> String:
	return url.strip_edges().to_lower().trim_suffix("/")
