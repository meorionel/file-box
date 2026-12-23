# Run the npm-provided workerd binary in a standard Linux filesystem on NixOS.
# This does not enable nix-ld or modify the host's /lib or installed packages.
{ pkgs ? import <nixpkgs> {} }:
pkgs.buildFHSEnv {
  name = "filebox-runtime";
  targetPkgs = p: [ p.nodejs_24 p.bun p.glibc p.stdenv.cc.cc.lib ];
  runScript = "bash";
}
