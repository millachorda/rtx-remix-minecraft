# Version Audit

## Minecraft Versions

| Version | Path | Support Tier |
|---------|------|--------------|
| 1.21.1 | versions/1.21.1/ | active |
| 26.3 | versions/26.3/ | primary |

## RTX Remix Versions

| Type | Versions Found |
|------|----------------|
| Minecraft 1.21.1 | 1.x branch |
| Minecraft 26.3 | 26.x branch |

## Loaders Per Version

### 1.21.1 (active)
- **Default Loader:** NeoForge
- **Fabric:** active
- **Forge:** active  
- **NeoForge:** active

### 26.3 (primary)
- **Default Loader:** Fabric
- **Fabric:** active
- **Forge:** active
- **NeoForge:** active

## Declared Targets (from project-state.json)

1. **26.3** - Primary target, Fabric default loader, Java 21 target, dataVersion 4500, OpenGL backend
2. **1.21.1** - Active target, NeoForge default loader, Java 21 target, dataVersion 2105, OpenGL backend

## Version Ranges
- 26.3: `[26.3,27.0)`
- 1.21.1: `[1.21.1,1.22)`

## Key Configuration Files
- `project-state.json` - Schema versioned authority for Minecraft targets, Java targets, support tiers, loader catalogs, dependency pins, module paths