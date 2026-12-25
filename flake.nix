{
  description = "File Box Desktop — local-first file sharing";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixpkgs-unstable";
    bun2nix = {
      url = "github:nix-community/bun2nix/2.1.2";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs = { self, nixpkgs, bun2nix, ... }:
    let
      systems = [ "x86_64-linux" "aarch64-linux" ];
      forAllSystems = nixpkgs.lib.genAttrs systems;
    in {
      packages = forAllSystems (system:
        let
          pkgs = import nixpkgs { inherit system; };
          package = pkgs.callPackage ./nix/package.nix {
            bun2nix = bun2nix.packages.${system}.default;
          };
        in {
          file-box = package;
          default = package;
        });
      apps = forAllSystems (system: {
        file-box = {
          type = "app";
          program = "${self.packages.${system}.file-box}/bin/filebox";
        };
        default = self.apps.${system}.file-box;
      });
      checks = forAllSystems (system: {
        package = self.packages.${system}.file-box;
      });
      homeManagerModules.default = import ./nix/home-manager.nix { inherit self; };
    };
}
