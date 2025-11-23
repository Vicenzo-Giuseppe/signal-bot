{inputs, cell}:
let
  inherit (inputs) nixpkgs;
  pkgs = nixpkgs;
in
{
  default = pkgs.mkShell {
    name = "signal-bot";

    buildInputs = with pkgs; [
      # Java / Kotlin / Gradle (for Signal API)
      openjdk21
      gradle

      # Go toolchain (for Signal TUI)
      go
      gotools
      gopls
      go-outline
      gocode-gomod
      gopkgs
      godef
      golint

      # Build tools
      gnumake
      gcc

      # Development tools
      git
      curl
      jq

      # Optional: CLI tools for debugging
      signal-cli

      # Debugging
      delve # Go debugger
    ];

    shellHook = ''
      echo "🚀 Signal Bot Development Environment"
      echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
      echo "Java: $(java -version 2>&1 | grep version | head -1)"
      echo "Go: $(go version | awk '{print $3}')"
      echo ""
      echo "Available commands:"
      echo "  nix run                              - Run Signal Bot (API + TUI)"
      echo "  cd main/signal-bot/api && ./gradlew run  - Run API only"
      echo "  cd main/signal-bot/api && ./gradlew test - Test API"
      echo "  cd main/signal-bot/tui && go run .   - Run TUI only"
      echo ""
    '';

    CGO_ENABLED = "1";
  };
}
