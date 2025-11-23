{
  inputs = {
    std = {
      url = "github:divnix/std";
      inputs.nixpkgs.follows = "nixpkgs";
      inputs.devshell.url = "github:numtide/devshell";
    };
    nixpkgs.url = "nixpkgs/nixos-unstable";
    gradle.url = "github:raphiz/buildGradleApplication";
  };
  outputs = {
    std,
    nixpkgs,
    self,
    ...
  } @ inputs:
    with std;
      growOn {
        inherit inputs;
        cellsFrom = ./main;
        cellBlocks = [
          (blockTypes.devshells "shell")
          (blockTypes.runnables "run")
        ];
      }
      {
        packages = std.harvest self [["api" "run"] ["tui" "run"] ["bot" "run"]];
        devShells = std.harvest self ["bot" "shell"];
      };
}
