# UI Specifications: Plug & Play Minecraft Launcher

## Main Window

### Layout Structure
- **Central widget** with vertical layout (`QVBoxLayout`)
- **Top section**: Version selection controls
- **Middle section**: Installation progress area
- **Bottom section**: Status bar

### Version Selection Row
- **Minecraft version dropdown** (`QComboBox`): Pre-populated with common versions (1.20.1, 1.20.4, 1.19.2, etc.)
- **Mod loader toggle row** with three options:
  - **Fabric** (`QRadioButton`): Default selected
  - **Forge** (`QRadioButton`)
  - **NeoForge** (`QRadioButton`)
- **Group**: All toggle inside a `QGroupBox` labeled "Mod Loader"

### Install Button
- **Primary button**: "Instalar todo automaticamente" (`QPushButton`)
- **Size**: Minimum height 40px, spans full width
- **Action**: Triggers auto-installation pipeline
- **State**: Disabled while installation is in progress

### Progress Area
- **Progress bar** (`QProgressBar`): Shows installation progress (0-100%)
- **Current task label** (`QLabel`): Describes what's being installed (e.g., "Descargando Fabric...")
- **ETA label** (`QLabel`): Estimated time remaining
- **Cancel button** (`QPushButton`): "Cancelar" (appears during installation)

### Status Bar (Bottom)
- **Connection status** (`QLabel`): "Sin conexión" / "Conexión OK"
- **Last error message** (`QLabel`): Hidden by default, shows on error

## UI Minimalist Style (tipo TLauncher)

### Color Scheme
- **Background**: Dark `#2b2b2b` (matching TLauncher aesthetic)
- **Cards/panels**: Slightly lighter `#3c3c3c`
- **Text**: White `#ffffff` for main, `#aaaaaa` for secondary
- **Accents**: Orange `#ff6b35` for active elements
- **Success green**: `#4caf50` for completed steps

### Typography
- **Font**: Segoe UI or system default, 10-12pt
- **Headers**: Bold, 14pt
- **Monospace**: For version strings and progress details

### Spacing
- **Horizontal gutter**: 16px (as per artifact design)
- **Vertical spacing**: 8px between rows, 16px between major sections
- **Corner radius**: 4px on all panels

### Component Specs

| Component | Class | Min Size | Max Size |
|-----------|-------|----------|----------|
| Version dropdown | QComboBox | 200px | 400px |
| Mod loader radio | QRadioButton | - | - |
| Install button | QPushButton | 120px (height) | - |
| Progress bar | QProgressBar | - | - |
| Status label | QLabel | - | - |

### Error Handling
- **Network errors**: Show modal `QMessageBox` with details + "Retry" button
- **Installation errors**: Append to status bar in red, offer "Retry" action
- **Validation errors**: Inline, red text next to invalid field (e.g., "Version no compatible")

### Compatibility
- **Windows 10/11**: Full support, DPI-aware
- **Windows 8.1**: Supported but may have scaling issues
- **Not supported**: Windows 7 or earlier

## Installation Pipeline (on "Instalar todo automaticamente")

1. Validate selected version + mod loader combo
2. Download installer binary for that combo
3. Extract to `versions/{version}/{modloader}/`
4. Generate `launcher_profiles.json` entry
5. Update `options.txt` with selected mod loader settings
6. Show progress per step
7. On completion: enable button, show success message

## Technical Requirements

- **Framework**: PyQt5 (PyQt5.QtWidgets, QtCore, QtGui)
- **Python 3.8+**
- **No external dependencies** beyond PyQt5 (check if pre-installed)
- **Single executable** preferred (use PyInstaller/nuitka for bundling)
- **Startup time**: < 2s on SSD

## File Structure (proposed)

```
rtg/LauncherGUI/
├── ui-specs.md          ← This file (specifications)
├── launcher.py          ← Main GUI code
├── installer.py         ← Installation pipeline logic
├── styles.qss           ← QSS stylesheet for minimalist look
└── icons/               ← App icons (16x16, 32x32, 256x256)
```

## Open Questions
- Should we support command-line args for headless mode?
- Where should version list be sourced from (hardcoded vs API)?
- Should we include Java runtime detection/selection?