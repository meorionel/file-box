{ self }:
{ config, lib, pkgs, ... }:
let
  cfg = config.programs.file-box;
  managedPackage = pkgs.symlinkJoin {
    name = "file-box-home-manager";
    paths = [ cfg.package ];
    nativeBuildInputs = [ pkgs.makeWrapper ];
    postBuild = ''
      wrapProgram "$out/bin/filebox" \
        --set FILE_BOX_MANAGED_AUTOSTART ${if cfg.autostart then "1" else "0"}
    '';
    meta.mainProgram = "filebox";
  };
  exe = "${managedPackage}/bin/filebox";
in {
  options.programs.file-box = {
    enable = lib.mkEnableOption "File Box Desktop (user session)";
    package = lib.mkOption {
      type = lib.types.package;
      default = self.packages.${pkgs.stdenv.hostPlatform.system}.default;
      description = "File Box package to install (must expose bin/filebox).";
    };
    autostart = lib.mkEnableOption "File Box at graphical login (without opening the browser)";
    autostartMethod = lib.mkOption {
      type = lib.types.enum [ "systemd" "xdg" "manual" ];
      default = "systemd";
      description = ''
        Login mechanism. systemd uses the user's graphical-session.target;
        xdg requires a desktop that implements XDG Autostart;
        manual leaves the login hook to the compositor's declarative config.
      '';
    };
  };

  config = lib.mkIf cfg.enable (lib.mkMerge [
    {
      home.packages = [ managedPackage ];
    }
    (lib.mkIf (cfg.autostart && cfg.autostartMethod == "systemd") {
      systemd.user.services.file-box = {
        Unit = {
          Description = "File Box Desktop";
          PartOf = [ "graphical-session.target" ];
          After = [ "graphical-session-pre.target" ];
        };
        Service = {
          Type = "simple";
          ExecStart = "${exe} --autostart";
          Environment = [ "DBUS_SESSION_BUS_ADDRESS=unix:path=%t/bus" ];
          Restart = "on-failure";
          RestartSec = 3;
        };
        Install.WantedBy = [ "graphical-session.target" ];
      };
    })
    (lib.mkIf (cfg.autostart && cfg.autostartMethod == "xdg") {
      xdg.configFile."autostart/file-box.desktop".text = ''
        [Desktop Entry]
        Type=Application
        Name=File Box
        Exec=${exe} --autostart
        Icon=file-box
        Terminal=false
        StartupNotify=false
      '';
    })
  ]);
}
