{ lib
, stdenv
, bun2nix
, makeWrapper
, makeDesktopItem
, xdg-utils
}:
let
  target = {
    x86_64-linux = "bun-linux-x64";
    aarch64-linux = "bun-linux-arm64";
  }.${stdenv.hostPlatform.system} or (throw "Unsupported File Box platform");
  desktopItem = makeDesktopItem {
    name = "file-box";
    desktopName = "File Box";
    comment = "Share files between devices";
    exec = "filebox";
    icon = "file-box";
    terminal = false;
    categories = [ "Network" "FileTransfer" ];
  };
in stdenv.mkDerivation {
  pname = "file-box";
  version = (builtins.fromJSON (builtins.readFile ../file-box-desktop/package.json)).version;
  src = lib.cleanSource ../file-box-desktop;
  strictDeps = true;

  nativeBuildInputs = [ bun2nix.hook makeWrapper ];
  bunDeps = bun2nix.fetchBunDeps { bunNix = ./bun-deps.nix; };
  bunInstallFlags = [ "--frozen-lockfile" "--linker=hoisted" "--backend=copyfile" ];
  # All build tools ship their prebuilt platform packages; dbus-next uses
  # Bun's Unix sockets rather than the optional native usocket addon.
  dontRunLifecycleScripts = true;
  # The embedded Bun program is appended to the ELF. Stripping or patchelf
  # after compilation can corrupt it. The native Nixpkgs Bun is already patched.
  dontFixup = true;

  buildPhase = ''
    runHook preBuild
    bun ${./update-bun-deps.mjs} bun.lock ${./bun-deps.json} --check
    bun run typecheck
    bun test tests/launch.test.ts
    # The legacy XDG launcher test uses /bin/sh (not guaranteed in a Nix sandbox).
    bun test tests/linux-autostart.test.ts --test-name-pattern "declarative autostart"
    FILE_BOX_NATIVE_COMPILE=1 bun run package ${target}
    runHook postBuild
  '';

  installPhase = ''
    runHook preInstall
    mkdir -p "$out/lib/file-box" "$out/bin" "$out/share/applications" "$out/share/pixmaps"
    cp -r release/${target}/. "$out/lib/file-box/"
    install -m 644 assets/toolbox-robot.png "$out/share/pixmaps/file-box.png"
    cp ${desktopItem}/share/applications/file-box.desktop "$out/share/applications/"
    # The real executable stays next to client/ and assets/ (including SNI
    # pixels). Do not cd to the store or redirect user data there.
    makeWrapper "$out/lib/file-box/filebox" "$out/bin/filebox" \
      --prefix PATH : ${lib.makeBinPath [ xdg-utils ]} \
      --set-default FILE_BOX_MANAGED_AUTOSTART 0
    test -x "$out/lib/file-box/filebox"
    test -f "$out/lib/file-box/client/index.html"
    test -f "$out/lib/file-box/client/monaco/vs/loader.js"
    test -f "$out/lib/file-box/assets/tray-32.argb"
    runHook postInstall
  '';

  meta = {
    description = "Local and remote cross-device file sharing";
    homepage = "https://github.com/meorionel/file-box";
    license = lib.licenses.mit;
    platforms = [ "x86_64-linux" "aarch64-linux" ];
    mainProgram = "filebox";
  };
}
