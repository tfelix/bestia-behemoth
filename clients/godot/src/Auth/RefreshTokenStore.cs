using System;
using System.Security.Cryptography;
using System.Text;
using Godot;

namespace BestiaBehemothClient.Auth
{
  /// <summary>
  /// Where the token that skips the passkey ceremony is kept between runs of the game, one file per login server.
  /// A token is only ever read for the server that issued it: any other could sign in there with it.
  /// </summary>
  /// <remarks>
  /// <para>
  /// Encrypted with a key derived from the machine id, which is obfuscation rather than protection:
  /// a desktop game has no secret store to put this in, and anything the game can decrypt on its own
  /// a program running as the same user can decrypt too. What it does buy is that the file is useless
  /// on another machine and is not a token sitting in plain text in a backup or a screenshot.
  /// </para>
  /// <para>
  /// That trade is bounded by what the token can do. It cannot create an account, enrol a passkey or
  /// change anything: it exchanges for the same short-lived zone ticket the ceremony produces, and the
  /// server retires it on every use, so a copy stops working the moment the real client starts the game.
  /// </para>
  /// </remarks>
  public static class RefreshTokenStore
  {
    /// <summary>The stored token, or null if there is none or it could not be read back.</summary>
    public static string Load(string loginServerUrl)
    {
      var path = PathOf(loginServerUrl);

      if (!FileAccess.FileExists(path))
      {
        return null;
      }

      using var file = FileAccess.OpenEncryptedWithPass(path, FileAccess.ModeFlags.Read, Key());

      if (file == null)
      {
        // Wrong key (the file was copied from another machine), truncated write, corrupt file. None of
        // them are recoverable and all of them mean the same thing to the caller: sign in again.
        GD.PushWarning($"RefreshTokenStore: discarding unreadable {path} ({FileAccess.GetOpenError()})");
        Clear(loginServerUrl);

        return null;
      }

      var token = file.GetAsText().Trim();

      return string.IsNullOrEmpty(token) ? null : token;
    }

    /// <summary>
    /// Replaces whatever was stored. Called after every successful exchange and refresh, because the
    /// server retires the token it was given and the successor is the only one that still works.
    /// </summary>
    public static void Save(string loginServerUrl, string refreshToken)
    {
      var path = PathOf(loginServerUrl);

      if (string.IsNullOrEmpty(refreshToken))
      {
        Clear(loginServerUrl);

        return;
      }

      using var file = FileAccess.OpenEncryptedWithPass(path, FileAccess.ModeFlags.Write, Key());

      if (file == null)
      {
        // Not fatal: the player is signed in either way, they just get the browser again next time.
        GD.PushWarning($"RefreshTokenStore: could not write {path} ({FileAccess.GetOpenError()})");

        return;
      }

      file.StoreString(refreshToken);
    }

    public static void Clear(string loginServerUrl)
    {
      var path = PathOf(loginServerUrl);

      if (FileAccess.FileExists(path))
      {
        DirAccess.RemoveAbsolute(ProjectSettings.GlobalizePath(path));
      }
    }

    /// <summary>
    /// The file of one login server. Differences that name the same server - case of the host, a default port, a
    /// closing slash - name the same file.
    /// </summary>
    public static string PathOf(string loginServerUrl)
    {
      var address = Uri.TryCreate(loginServerUrl.Trim(), UriKind.Absolute, out var uri)
        ? uri.AbsoluteUri.TrimEnd('/')
        : loginServerUrl;
      var hash = Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(address)));

      return $"user://session_{hash[..16].ToLowerInvariant()}.dat";
    }

    /// <summary>
    /// Ties the file to this installation. Not a secret - <c>OS.GetUniqueId</c> is readable by anything
    /// running here - and not stable across a reinstall on some platforms, where an unreadable file is
    /// handled the same way a missing one is.
    /// </summary>
    private static string Key()
    {
      var machineId = OS.GetUniqueId();

      return string.IsNullOrEmpty(machineId) ? "bestia-behemoth-session" : machineId;
    }
  }
}
