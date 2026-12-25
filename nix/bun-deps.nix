# All current dependencies are public npm registry tarballs. SRI hashes are
# taken directly from file-box-desktop/bun.lock (see update-bun-deps.mjs).
{ fetchurl, ... }:
builtins.mapAttrs (identity: hash:
  let
    match = builtins.match "(.+)@([^@]+)" identity;
    name = builtins.elemAt match 0;
    version = builtins.elemAt match 1;
    tarName = builtins.elemAt (builtins.match "(.*/)?([^/]+)" name) 1;
  in fetchurl {
    url = "https://registry.npmjs.org/${name}/-/${tarName}-${version}.tgz";
    inherit hash;
  }
) (builtins.fromJSON (builtins.readFile ./bun-deps.json))
