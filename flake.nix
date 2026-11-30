{
  description = "Food Manager development environment";

  inputs = {
    nixpkgs.url = "github:nixos/nixpkgs/nixos-unstable";
    flake-utils.url = "github:numtide/flake-utils";
  };

  outputs =
    { nixpkgs, flake-utils, ... }:
    flake-utils.lib.eachDefaultSystem (
      system:
      let
        pkgs = import nixpkgs { inherit system; };
      in
      {
        devShells.default = pkgs.mkShell {
          packages = with pkgs; [
            jdk21
            maven
            nodejs_22
            postgresql_17
            docker-client
            just
            openssl
          ] ++ pkgs.lib.optionals pkgs.stdenv.isLinux [ pkgs.docker-compose ];

          JAVA_HOME = pkgs.jdk21.home;
        };
      }
    );
}
