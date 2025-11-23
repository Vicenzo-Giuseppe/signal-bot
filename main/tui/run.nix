{
  inputs,
  cell,
}: let
  inherit (inputs) nixpkgs;
  pkgs = nixpkgs;
in {
  tui = pkgs.buildGoModule rec {
    pname = "tui";
    version = "1.0.0";
    src = ./.;

    vendorHash = "sha256-5iJo6aKzM24j+VkfNytVG7vW7YOYUOn0fgDjoBU3CaU=";

    meta = with pkgs.lib;  {
      description = "Signal TUI IA client with real-time messaging and SSE support";
      homepage = "https://github.com/yourusername/signal-tui";
      license = licenses.mit;
      maintainers = [];
      mainProgram = pname;
    };
  };
}
