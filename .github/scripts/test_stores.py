import unittest

import stores

FABRIC, FORGE = "RTX-Remix-1.21.1-Fabric.jar", "RTX-Remix-26.4.1-Forge.jar"


class StoresTest(unittest.TestCase):
    def test_only_mod_jars_are_targets(self):
        self.assertEqual(stores.target(FABRIC), ("1.21.1", "Fabric"))
        for other in ("accesstransformers-10.0.1.jar", "RTX-Remix-runtime-win64.zip", "PRUEBA-Radeon-26.3-Fabric.jar",
                      "RTX-Remix-26.3-Fabric-FSR.jar"):
            self.assertIsNone(stores.target(other))

    def test_matrix_orders_versions_as_numbers_and_repeats_them_per_site(self):
        names = ["RTX-Remix-1.21.10-Forge.jar", "RTX-Remix-1.21.2-Forge.jar", "index.json"]
        jobs = stores.matrix(names, ["modrinth", "curseforge"])["include"]
        self.assertEqual([j["jar"] for j in jobs], [names[1], names[0]] * 2)
        self.assertEqual([j["site"] for j in jobs], ["modrinth"] * 2 + ["curseforge"] * 2)

    def test_only_fabric_needs_fabric_api(self):
        self.assertEqual(len(stores.modrinth_data("x", FABRIC, "1", "n")["dependencies"]), 1)
        self.assertEqual(stores.modrinth_data("x", FORGE, "1", "n")["dependencies"], [])
        self.assertIn("relations", stores.curseforge_data(FABRIC, "1", "n"))
        self.assertNotIn("relations", stores.curseforge_data(FORGE, "1", "n"))

    def test_every_target_has_its_own_version_number(self):
        numbers = {stores.modrinth_data("x", f"RTX-Remix-1.21.1-{l}.jar", "1", "n")["version_number"]
                   for l in ("Fabric", "Forge", "NeoForge")}
        self.assertEqual(len(numbers), 3)


if __name__ == "__main__":
    unittest.main()
