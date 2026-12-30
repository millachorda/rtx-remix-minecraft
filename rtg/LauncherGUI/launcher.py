#!/usr/bin/env python3
"""Plug & Play Minecraft Launcher GUI - PyQt5"""

import sys
import subprocess
from pathlib import Path

from PyQt5.QtWidgets import (
    QApplication, QMainWindow, QWidget, QVBoxLayout, QHBoxLayout,
    QComboBox, QRadioButton, QButtonGroup, QPushButton, QProgressBar,
    QLabel, QGroupBox, QMessageBox, QStyle
)
from PyQt5.QtCore import Qt, QThread, pyqtSignal, QSize
from PyQt5.QtGui import QIcon, QFont


# ── Constants ──────────────────────────────────────────────────────
WINDOW_TITLE = "Launcher Plug & Play"
WINDOW_SIZE = QSize(400, 320)

MINECRAFT_VERSIONS = [
    "1.21.1 (NeoForge)",
    "1.20.1 (Forge)",
    "1.20.4 (Forge)",
    "1.19.2 (Fabric)",
    "1.18.2 (Forge)",
    "1.16.5 (Fabric)",
]

MOD_LOADER_FABRIC = "fabric"
MOD_LOADER_FORGE = "forge"
MOD_LOADER_NEOFORGE = "neoforge"


# ── Worker Thread ──────────────────────────────────────────────────
class InstallThread(QThread):
    """Background thread for auto-installation to keep UI responsive."""

    progress = pyqtSignal(int, str)  # percent, status_text
    finished = pyqtSignal(bool, str)  # success, message
    error = pyqtSignal(str)  # error message

    def run(self):
        """Run the installation pipeline."""
        try:
            version = self._get_selected_version()
            mod_loader = self._get_selected_mod_loader()

            self.progress.emit(0, "Validando versión y mod loader...")

            # Step 1: Validate
            if not version or not mod_loader:
                self.finished.emit(False, "No hay versión o mod loader seleccionado")
                return

            self.progress.emit(20, "Descargando instalador...")

            # Step 2: Determine download URL based on version/modloader
            url = self._get_installer_url(version, mod_loader)
            if not url:
                self.finished.emit(False, f"No hay instalador para {version} + {mod_loader}")
                return

            # Step 3: Download (simplified - would use requests in real app)
            import tempfile, os
            dest_dir = Path.cwd() / "versions" / version / mod_loader
            dest_dir.mkdir(parents=True, exist_ok=True)

            self.progress.emit(40, "Extrayendo archivos...")

            # Step 4: Extract (placeholder - real implementation would unzip)
            # For demo: create marker files
            (dest_dir / "installed").touch()

            self.progress.emit(80, "Generando configuración...")

            # Step 5: Generate launcher profiles (placeholder)
            # In real app: write launcher_profiles.json entry

            self.progress.emit(100, "Instalación completada!")
            self.finished.emit(True, f"Minecraft {version} con {mod_loader} instalado")

        except Exception as e:
            self.error.emit(str(e))
            self.finished.emit(False, f"Error durante la instalación: {e}")

    def _get_selected_version(self):
        """Get selected version from main window."""
        return None  # placeholder

    def _get_selected_mod_loader(self):
        """Get selected mod loader from main window."""
        return None  # placeholder

    def _get_installer_url(self, version, mod_loader):
        """Get download URL for version + modloader combo."""
        # Map versions to installers
        version_map = {
            ("1.21.1", MOD_LOADER_NEOFORGE): "https://example.com/neoforge-1.21.1.jar",
            ("1.20.1", MOD_LOADER_FORGE): "https://example.com/forge-1.20.1.jar",
            ("1.20.4", MOD_LOADER_FORGE): "https://example.com/forge-1.20.4.jar",
            ("1.19.2", MOD_LOADER_FABRIC): "https://example.com/fabric-1.19.2.jar",
            ("1.18.2", MOD_LOADER_FORGE): "https://example.com/forge-1.18.2.jar",
            ("1.16.5", MOD_LOADER_FABRIC): "https://example.com/fabric-1.16.5.jar",
        }
        major_minor = version.split(" ")[0].split(".")[:2]
        key = (f"{major_minor[0]}.{major_minor[1]}", mod_loader)
        return version_map.get(key)


# ── Main Window ────────────────────────────────────────────────────
class LauncherWindow(QMainWindow):
    """Main window for the Plug & Play Minecraft Launcher."""

    def __init__(self):
        super().__init__()
        self.setWindowTitle(WINDOW_TITLE)
        self.resize(*WINDOW_SIZE)
        self.setFixedSize(self.size())

        # Central widget & layout
        central = QWidget()
        self.setCentralWidget(central)
        layout = QVBoxLayout(central)
        layout.setContentsMargins(20, 20, 20, 20)
        layout.setSpacing(16)

        # ── Version Selection ──────────────────────────────────────
        # Version label + combo
        version_layout = QHBoxLayout()
        version_label = QLabel("Versión de Minecraft:")
        version_label.setFont(QFont("", 10, QFont.Bold))
        version_layout.addWidget(version_label)

        self.version_combo = QComboBox()
        self.version_combo.addItems(MINECRAFT_VERSIONS)
        # Select first by default
        self.version_combo.setCurrentIndex(0)
        version_layout.addWidget(self.version_combo)
        layout.addLayout(version_layout)

        # ── Mod Loader Selection ───────────────────────────────────
        mod_loader_group = QGroupBox("Mod Loader")
        mod_loader_group.setFont(QFont("", 10, QFont.Bold))
        ml_layout = QHBoxLayout(mod_loader_group)

        self.fabric_radio = QRadioButton("Fabric")
        self.fabric_radio.setChecked(True)  # default
        ml_layout.addWidget(self.fabric_radio)

        self.forge_radio = QRadioButton("Forge")
        ml_layout.addWidget(self.forge_radio)

        self.neoforge_radio = QRadioButton("NeoForge")
        ml_layout.addWidget(self.neoforce_radio)

        # Group them
        self.ml_group = QButtonGroup()
        self.ml_group.addButton(self.fabric_radio)
        self.ml_group.addButton(self.forge_radio)
        self.ml_group.addButton(self.neoforce_radio)

        layout.addWidget(mod_loader_group)

        # ── Install Button ─────────────────────────────────────────
        self.install_btn = QPushButton("Instalar todo automaticamente")
        self.install_btn.setMinimumHeight(40)
        self.install_btn.clicked.connect(self._on_install)
        layout.addWidget(self.install_btn)

        # ── Progress Area ──────────────────────────────────────────
        self.progress_bar = QProgressBar()
        self.progress_bar.setVisible(False)
        layout.addWidget(self.progress_bar)

        self.task_label = QLabel("")
        self.task_label.setVisible(False)
        layout.addWidget(self.task_label)

        # ── Install Thread ─────────────────────────────────────────
        self.install_thread = None

        # ── Status bar ─────────────────────────────────────────────
        self.status_label = QLabel("Sin conexión")
        self.status_label.setStyleSheet("color: #ff6b35;")
        layout.addWidget(self.status_label)

    def _on_install(self):
        """Handle install button click."""
        self.install_btn.setEnabled(False)
        self.progress_bar.setVisible(True)
        self.progress_bar.setValue(0)
        self.task_label.setVisible(True)
        self.task_label.setText("Iniciando instalación...")
        self.status_label.setText("Instalando...")

        self.install_thread = InstallThread()
        self.install_thread.progress.connect(self._on_progress)
        self.install_thread.finished.connect(self._on_finished)
        self.install_thread.error.connect(self._on_error)
        self.install_thread.start()

    def _on_progress(self, percent, text):
        """Update progress bar and task label."""
        self.progress_bar.setValue(percent)
        self.task_label.setText(text)

    def _on_finished(self, success, message):
        """Handle installation completion."""
        self.install_btn.setEnabled(True)
        self.progress_bar.setVisible(False)
        self.task_label.setVisible(False)

        if success:
            self.status_label.setText("Conexión OK")
            QMessageBox.information(self, "Éxito", message)
        else:
            self.status_label.setText("Error")
            QMessageBox.critical(self, "Error", message)

    def _on_error(self, error_msg):
        """Handle installation error."""
        self.install_btn.setEnabled(True)
        self.progress_bar.setVisible(False)
        self.task_label.setVisible(False)
        self.status_label.setText("Error")
        QMessageBox.critical(self, "Error de instalación", error_msg)


# ── Entry Point ────────────────────────────────────────────────────
def main():
    app = QApplication(sys.argv)
    app.setStyle("Windows")  # or "Fusion" for cross-platform look
    window = LauncherWindow()
    window.show()
    sys.exit(app.exec_())


if __name__ == "__main__":
    main()