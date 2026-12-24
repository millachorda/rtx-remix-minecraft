# Integration TODO (from agent reports)

## Particles/weather/sky agent (done)
- mixins.json client: add ParticleGroupAccessor, ParticleGroupMixin, ParticleResourcesAccessor, SkyRendererMixin, WeatherEffectRendererMixin
- entity/HeldItemEffectsRenderer.java:147 sprite set lookup -> ((ParticleResourcesAccessor)((ParticleManagerAccessor) client.particleEngine).getParticleResources()).getSpriteSets().get(BuiltInRegistries.PARTICLE_TYPE.getKey(particle))
- NeoForgeClientBootstrap: delete onRegisterShaders + its addListener
- delete assets/rtx-remix-renderer/shaders/core/rain_refraction.json
- WorldRendererMixin: remove renderSnowAndRain capture hooks, drawStars capture, WorldRendererStarAccess/WorldRendererCloudAccess impls; delete both interfaces + entries in RemixJavaBoundaryTest
- Gaps: item-atlas particles not captured (needs item atlas material in texture side + branch in MinecraftParticleCapture)

## Textures/lights/UI/logic agent (done)
- mixins.json: remove ChunkHolderMixin, ServerChunkManagerMixin ("mixins"); NativeImageUploadMixin, NativeImageAccessor, PlayerSkinTextureMixin ("client")
- mixins.json client add: BitmapFontImageMixin, ClientClockInstanceAccessor, CommandEncoderGlyphUploadMixin, SpriteAnimatedTextureAccessor, TextureAtlasSpriteAccessor, TextureAtlasSpriteMixin
- AT: remove ServerChunkCache$ChunkAndHolder (3 lines); optional remove now-public SpriteContents$FrameInfo index/time, $AnimatedTexture, frames, DataLayerStorageMap map, SkyDataLayerStorageMap, OptionInstance$SliderableValueSet
- delete terrain/ChunkHolderTickEntry.java
- entity/MinecraftEntityTextureSource: sprite.getX/getY -> MinecraftBlockAtlasSource.contentX/contentY(sprite)
- getPixelRGBA -> NativeImagePixels.abgr(image,x,y) in cloud/MinecraftCloudCapture, entity/EndPortalSurface, entity/MinecraftEntityTextureSource, sky/MinecraftSkyResourceSource
- getDayTime/setDayTime -> logic/WorldTimeOfDay anywhere else
- GlStateManagerUploadMixin: drop glyph-page mirroring
- tests: ZonePersistentStateTest, DynamicTextureCacheTest, LabPBRSidecarFilterTest
- docs: zones.dat path -> data/rtx_remix_renderer/zones.dat

## Frame/runtime/NeoForge agent (done)
- LevelExtractorMixin placed in M/mixin (draft) -> add to mixins.json client; BuiltChunkStorageSectionAccess must flag sections via 26.3 section-dirty tracker
- mixins.json remove VertexBufferMixin, GlStateManagerUploadMixin; neoforge.mixins.json remove WorldRendererNeoForgeMixin
- AT: remove GameRenderer getFov line; add: public ViewArea sections; public extract.LevelExtractor sectionUpdateTracker; public GameRenderer shouldRenderBlockOutline()Z
- lang: "key.category.rtx_remix_renderer.rtxremix": "RTX Remix"
- RemixFirstPersonPass.capture(FirstPersonHandsAndItemsRenderer, float, PoseStack, PlayerRenderState, FirstPersonHandsAndItemsRenderState) (entity agent)
- CopperBeaconBlock properties need setId
- tests: delete DynamicBufferUploadTest; NeoForgeLoaderResourcesTest drop WorldRendererNeoForgeMixin; delete WorldRendererStarAccess/CloudAccess + RemixJavaBoundaryTest entries
- AGENTS.md GLFW mentions wrong (now SDL3); forces OpenGL backend

## Terrain agent (done)
- mixins.json remove ClientChunkMixin, ClientChunkSnapshotAccess, BuiltChunkBuffersMixin
- vanilla-section.mixins.json: remove SectionBuilderMixin or delete file + MixinPackageBoundaryTest line 38 entry
- tests: NeoForgeTerrainHooksTest uses removed isCustomBlockModel; FarChunkProbeTest reference rewrite
- AT: remove RenderChunk, SectionTaskResult, RenderSection$RebuildTask, ChunkAndHolder x3; add LevelExtractor sectionUpdateTracker
- LevelExtractorMixin must call rtxremix$releaseFrameRegionBuilder after LevelRenderer.compileSections
- AGENTS.md stale refs (Weighted/Multipart mixins, SectionBuilderMixin)
- check MixinExtras version supports @Local in @ModifyArg (RebuildTaskMixin)

## Entity agent (done)
- RemixRenderer.captureFirstPersonModel -> RemixFirstPersonPass.capture(handsRenderer, partialTicks, poseStack, playerState, player); GameRendererMixin wrap FirstPersonHandsAndItemsRenderer.submitHandsWithItems inside GameRenderer.renderItemInHand (frame agent used (…,PlayerRenderState, FirstPersonHandsAndItemsRenderState) – reconcile)
- WorldRendererMixin: wrap submitBreakingBlockModel in LevelRenderer.submitBlockDestroyAnimation -> captureBlockDamageInPlace(pos, progress, (m,c)->{m.translate(blockState.getOffset(pos)); RemixBlockDamagePass.putBlockParts(m.last(), parts, c);})
- NeoForgeContent: copper beacon item Properties setId(ResourceKey.create(Registries.ITEM, BEACON_ID)).useBlockDescriptionPrefix() (verify exists)
- tests: RecyclingMatrixStackTest (rotate), RemixCapturingConsumerTest (putBakedQuad), CopperBeaconBlockEntityTest (ValueInput/Output)
- gaps: modded submitSpecial nodes not captured; glint dropped
