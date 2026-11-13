#!/usr/bin/env zsh
set -euo pipefail

# Navigate to the project root (works both from terminal and Finder double-click)
cd "$(dirname "$0")"

MODS_DIR="run/mods"
CONFIG_DIR="run/config"
mkdir -p "$MODS_DIR" "$CONFIG_DIR"

# Ensure Fabric Loader 0.19.5 accepts sodium-extra's metadata constraint (>=0.20.1)
cat > "$CONFIG_DIR/fabric_loader_dependencies.json" << 'EOF'
{
  "version": 1,
  "overrides": {
    "sodium-extra": {
      "-depends": {
        "fabricloader": ""
      }
    }
  }
}
EOF

# Verified compatible Minecraft 26.3 (Fabric) mod stack:
# - Fabric API (required by Sodium, Iris, Sodium Extra, EntityCulling)
# - Sodium 0.9.2 (matches Iris 1.11.7, Sodium Extra 0.9.5, and Afterglow hooks)
# - Iris 1.11.7 (OpenGL shaders; stands aside automatically when Vulkan is active)
# - Sodium Extra 0.9.5 + Reese's Sodium Options 2.2.5
# - Basic performance stack: Lithium, FerriteCore, ImmediatelyFast, EntityCulling
typeset -A MODS=(
  "fabric-api-0.166.0+26.3.jar"             "https://cdn.modrinth.com/data/P7dR8mSH/versions/998R2rNP/fabric-api-0.166.0%2B26.3.jar"
  "sodium-fabric-0.9.2+mc26.3.jar"          "https://cdn.modrinth.com/data/AANobbMI/versions/bAZQdGpg/sodium-fabric-0.9.2%2Bmc26.3.jar"
  "iris-fabric-1.11.7+mc26.3.jar"           "https://cdn.modrinth.com/data/YL57xq9U/versions/vTN4NRGW/iris-fabric-1.11.7%2Bmc26.3.jar"
  "sodium-extra-fabric-0.9.5+mc26.3.jar"    "https://cdn.modrinth.com/data/PtjYWJkn/versions/fs5l9Q1U/sodium-extra-fabric-0.9.5%2Bmc26.3.jar"
  "reeses-sodium-options-fabric-2.2.5+mc26.3.jar" "https://cdn.modrinth.com/data/Bh37bMuy/versions/EfchygKx/reeses-sodium-options-fabric-2.2.5%2Bmc26.3.jar"
  "lithium-fabric-0.26.3+mc26.3.jar"        "https://cdn.modrinth.com/data/gvQqBUqZ/versions/fWv5bnZk/lithium-fabric-0.26.3%2Bmc26.3.jar"
  "ferritecore-9.0.0-fabric.jar"            "https://cdn.modrinth.com/data/uXXizFIs/versions/d5ddUdiB/ferritecore-9.0.0-fabric.jar"
  "ImmediatelyFast-Fabric-1.17.1+26.3.jar"  "https://cdn.modrinth.com/data/5ZwdcRci/versions/3MP9UR23/ImmediatelyFast-Fabric-1.17.1%2B26.3.jar"
  "entityculling-fabric-1.11.3-mc26.3.jar"  "https://cdn.modrinth.com/data/NNAgCjsB/versions/X1g3VhTx/entityculling-fabric-1.11.3-mc26.3.jar"
)

for jar url in "${(@kv)MODS}"; do
  target="$MODS_DIR/$jar"
  if [[ ! -f "$target" ]]; then
    echo "Downloading $jar..."
    curl -fsSL "$url" -o "$target"
  fi
done

echo "Launching Minecraft 26.3 with Afterglow + Sodium + Iris + performance mods..."
exec ./gradlew runClient "$@"
