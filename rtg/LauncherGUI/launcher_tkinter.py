#!/usr/bin/env python3
"""Plug & Play Minecraft Launcher GUI - Tkinter"""

import sys
import subprocess
import os
import tkinter as tk
from tkinter import ttk, messagebox
from pathlib import Path
import threading
import time


# ── Constants ──────────────────────────────────────────────────────
WINDOW_TITLE = "Launcher Plug & Play"
WINDOW_GEOMETRY = "400x320"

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


# ── Install Worker ─────────────────────────────────────────────────
class InstallWorker:
    """Background worker for auto-installation."""

    def __init__(self, version, mod_loader, on_progress, on_finished, on_error):
        self.version = version
        self.mod_loader = mod_loader
        self.on_progress = on_progress
        self.on_finished = on_finished
        self.on_error = on_error
        self._stop = False

    def run(self):
        """Run installation in background thread."""
        try:
            if not self.version or not self.mod_loader:
                self.on_finished(False, "No hay versión o mod loader seleccionado")
                return

            self.on_progress(0, "Validando versión y mod loader...")

            # Determine installer URL
            url = self._get_installer_url(self.version, self.mod_loader)
            if not url:
                self.on_finished(
                    False, f"No hay instalador para {self.version} + {self.mod_loader}"
                )
                return

            self.on_progress(20, "Descargando instalador...")

            # Create destination directory
            import tempfile
            dest_dir = Path.cwd() / "versions" / self.version.replace(" ", "_") / self.mod_loader
            dest_dir.mkdir(parents=True, exist_ok=True)

            self.on_progress(40, "Extrayendo archivos...")

            # Simulate extraction - create marker file
            (dest_dir / "installed").touch()

            self.on_progress(60, "Generando configuración...")

            # Generate launcher profile entry (placeholder)
            # In real app: write launcher_profiles.json entry

            self.on_progress(80, "Finalizando instalación...")

            # Small delay to show progress
            time.sleep(0.5)

            self.on_progress(100, "Instalación completada!")
            self.on_finished(True, f"Minecraft {self.version} con {self.mod_loader} instalado")

        except Exception as e:
            self.on_error(str(e))

    def _get_installer_url(self, version, mod_loader):
        """Get download URL for version + modloader combo."""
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


# ── Main Application ───────────────────────────────────────────────
class LauncherApp:
    """Main application window for the Plug & Play Minecraft Launcher."""

    def __init__(self, root):
        self.root = root
        self.root.title(WINDOW_TITLE)
        self.root.geometry(WINDOW_GEOMETRY)
        self.root.resizable(False, False)
        self.root.configure(bg="#2b2b2b")

        # Selected values
        self.selected_version = tk.StringVar(value=MINECRAFT_VERSIONS[0])
        self.selected_mod_loader = tk.StringVar(value=MOD_LOADER_FABRIC)

        self._create_widgets()
        self._layout_widgets()

        # Install thread reference
        self.install_thread = None

    def _create_widgets(self):
        """Create all UI widgets."""
        # Version label
        self.version_label = tk.Label(
            self.root, text="Versión de Minecraft:", bg="#2b2b2b", fg="#ffffff",
            font=("Segoe UI", 10, "bold")
        )

        # Version combobox
        self.version_combo = ttk.Combobox(
            self.root, textvariable=self.selected_version,
            values=MINECRAFT_VERSIONS, state="readonly"
        )
        self.version_combo.current(0)

        # Mod loader group
        self.ml_group = tk.LabelFrame(
            self.root, text="Mod Loader", bg="#2b2b2b", fg="#ffffff",
            font=("Segoe UI", 10, "bold")
        )

        self.fabric_radio = tk.Radiobutton(
            self.ml_group, text="Fabric", variable=self.selected_mod_loader,
            value=MOD_LOADER_FABRIC, bg="#2b2b22", fg="#ffffff",
            selectcolor="#3c3c3c", activebackground="#2b2b2b",
            activeforeground="#ffffff", font=("Segoe UI", 10)
        )
        self.fabric_radio.select()

        self.forge_radio = tk.Radiobutton(
            self.ml_group, text="Forge", variable=self.selected_mod_loader,
            value=MOD_LOADER_FORGE, bg="#2b2b22", fg="#ffffff",
            selectcolor="#3c3c3c", activebackground="#2b2b2b",
            activeforeground="#ffffff", font=("Segoe UI", 10)
        )

        self.neoforce_radio = tk.Radiobutton(
            self.ml_group, text="NeoForge", variable=self.selected_mod_loader,
            value=MOD_LOADER_NEOFORGE, bg="#2b2b22", fg="#ffffff",
            selectcolor="#3c3c3c", activebackground="#2b2b2b",
            activeforeground="#ffffff", font=("Segoe UI", 10)
        )

        # Install button
        self.install_btn = tk.Button(
            self.root, text="Instalar todo automaticamente",
            bg="#ff6b35", fg="#ffffff", activebackground="#ff7c44",
            activeforeground="#ffffff", font=("Segoe UI", 10, "bold"),
            bd=0, cursor="hand2", command=self._on_install
        )

        # Progress bar
        self.progress = ttk.Progressbar(self.root, mode="determinate", length=300)
        self.progress_label = tk.Label(
            self.root, text="", bg="#2b2b22", fg="#aaaaaa",
            font=("Segoe UI", 9)
        )

        # Status label
        self.status_label = tk.Label(
            self.root, text="Sin conexión", bg="#2b2b22", fg="#ff6b35",
            font=("Segoe UI", 9)
        )

    def _layout_widgets(self):
        """Layout all widgets using grid geometry."""
        # Configure root grid
        self.root.columnconfigure(0, weight=1)
        self.root.rowconfigure(0, weight=1)

        # Version selection frame
        ver_frame = tk.Frame(self.root, bg="#2b2b22")
        ver_frame.grid(row=0, column=0, sticky="ew", padx=20, pady=(20, 8))
        ver_frame.columnconfigure(1, weight=1)

        self.version_label.grid(row=0, column=0, sticky="w")
        self.version_combo.grid(row=0, column=1, sticky="ew", padx=(8, 0))

        # Mod loader frame
        self.ml_group.grid(row=1, column=0, sticky="ew", padx=20, pady=8)
        # Will layout radios inside

        # Install button
        self.install_btn.grid(row=2, column=0, sticky="ew", padx=20, pady=16)

        # Progress area
        self.progress.grid(row=3, column=0, sticky="ew", padx=20, pady=(0, 8))
        self.progress_label.grid(row=4, column=0, sticky="w", padx=20)

        # Status label
        self.status_label.grid(row=5, column=0, sticky="w", padx=20, pady=(8, 20))

        # Mod loader radios
        self.fabric_radio.grid(row=0, column=0, sticky="w", padx=15)
        self.forge_radio.grid(row=0, column=1, sticky="w", padx=15)
        self.neoforce_radio.grid(row=0, column=2, sticky="w", padx=15)
        self.ml_group.columnconfigure((0, 1, 2), weight=1)

    def _on_install(self):
        """Handle install button click."""
        version = self.selected_version.get()
        mod_loader = self.selected_mod_loader.get()

        # Disable button
        self.install_btn.config(state="disabled", text="Instalando...")
        self.progress["value"] = 0
        self.progress_label.config(text="Iniciando instalación...")
        self.status_label.config(text="Instalando...")
        self.root.update_idletasks()

        # Start install worker in background thread
        self.install_thread = threading.Thread(
            target=self._install_worker,
            args=(version, mod_loader),
            daemon=True
        )
        self.install_thread.start()

        # Poll for completion
        self._check_thread()

    def _install_worker(self, version, mod_loader):
        """Run installation pipeline."""
        worker = InstallWorker(
            version, mod_loader,
            self._on_progress,
            self._on_finished,
            self._on_error
        )
        worker.run()

    def _on_progress(self, percent, text):
        """Update UI from install thread."""
        self.root.after(0, lambda: self._update_progress(percent, text))

    def _update_progress(self, percent, text):
        """Update progress bar and label."""
        self.progress["value"] = percent
        self.progress_label.config(text=text)

    def _on_finished(self, success, message):
        """Handle installation completion."""
        self.root.after(0, lambda: self._update_finished(success, message))

    def _update_finished(self, success, message):
        """Update UI after installation completes."""
        self.install_btn.config(state="normal", text="Instalar todo automaticamente")
        self.progress_label.config(text="")
        self.status_label.config(text="Conexión OK" if success else "Error")

        if success:
            messagebox.showinfo("Éxito", message)
        else:
            messagebox.showerror("Error", message)

    def _on_error(self, error_msg):
        """Handle installation error."""
        self.root.after(0, lambda: self._update_error(error_msg))

    def _update_error(self, error_msg):
        """Update UI on error."""
        self.install_btn.config(state="normal", text="Instalar todo automaticamente")
        self.progress_label.config(text="")
        self.status_label.config(text="Error")
        messagebox.showerror("Error de instalación", error_msg)

    def _check_thread(self):
        """Poll install thread status."""
        if self.install_thread is not None and self.install_thread.is_alive():
            self.root.after(100, self._check_thread)
        else:
            # Thread finished, re-enable button (already done in callbacks)
            pass


# ── Entry Point ────────────────────────────────────────────────────
def main():
    root = tk.Tk()
    app = LauncherApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()