package com.nvidia.rtxremix.installer;

public class Installer {
    public static void main(String[] args) {
        System.out.println("RTX Remix Minecraft Installer");
        if (args.length > 0) {
            System.out.println("Loader: " + args[0]);
        }
    }
}
