# Installer Config Schema (Small)

```json
{
  "$schema": "http://json-schema.org/draft-07/schema#",
  "title": "RTX Remix Installer Config",
  "type": "object",
  "properties": {
    "mode": {
      "type": "string",
      "enum": ["Install", "Upgrade", "Repair", "Uninstall", "Export"],
      "description": "Operation mode"
    },
    "launcher": {
      "type": "string",
      "enum": ["Prison", "Microsoft"],
      "description": "Prism launcher variant"
    },
    "modLoader": {
      "type": "string",
      "enum": ["Fabric", "Forge", "NeoForge"],
      "description": "Minecraft mod loader"
    },
    "minecraftVersion": {
      "type": "string",
      "pattern": "^(2[6]\\.(0|1|2|3)|1\\.(16\\.[5-9]|1\\.[0-9]{2}|2\\.[0-1]\\.[0-9]))$",
      "description": "Minecraft or RTX Remix version"
    },
    "unattended": {
      "type": "boolean",
      "description": "Headless mode flag"
    },
    "acknowledgeDataLoss": {
      "type": "boolean",
      "description": "Required for Uninstall in unattended mode"
    },
    "outputPath": {
      "type": "string",
      "format": "path",
      "description": "Required for Export mode"
    }
  },
  "required": ["mode"],
  "if": { "properties": { "mode": { "const": "Uninstall" } } },
  "then": { "required": ["acknowledgeDataLoss"] },
  "if": { "properties": { "mode": { "const": "Export" } } },
  "then": { "required": ["outputPath"] }
}
```