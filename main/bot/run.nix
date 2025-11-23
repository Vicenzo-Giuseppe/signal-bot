{
  inputs,
  cell,
}: let
  inherit (inputs) nixpkgs;
  pkgs = nixpkgs;
  # Access API and TUI runners from other cells
  apiCell = (import ../api/run.nix { inherit inputs; cell = {}; });
  tuiCell = (import ../tui/run.nix { inherit inputs; cell = {}; });
in {
  default = pkgs.writeShellScriptBin "bot" ''
    API_LOG="/tmp/signal-bot.log"
    API_PID=""
    
    # Cleanup function to kill both API and TUI
    cleanup() {
      if [ -n "$API_PID" ]; then
        kill $API_PID 2>/dev/null || true
        wait $API_PID 2>/dev/null || true
      fi
    }
    
    # Set up trap for INT, TERM, and EXIT signals
    trap cleanup INT TERM EXIT
    
    # Start API in background with logs redirected to file
    ${pkgs.lib.getExe' apiCell.api "api"} >> "$API_LOG" 2>&1 &
    API_PID=$!
    
    # Give API time to start
    sleep 2
    
    # Start TUI in foreground and wait for it
    ${pkgs.lib.getExe' tuiCell.tui "tui"}
    
    # If we reach here, TUI exited
    exit 0
  '';
}
