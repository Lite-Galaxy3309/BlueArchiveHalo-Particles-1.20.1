# Particle preset audit

Source references:

- https://github.com/AzusaKe/Halo
- https://github.com/AzusaKe/Ba-Halo-Definition

The particle plugin uses `src/main/resources/halo-presets.csv` and the matching `assets/<namespace>/halo_definitions/<id>.json` resources. The CSV contains 72 entries. Every entry has a definition and at least one PNG texture reference.

## Conversion contract

- JSON `positioning.offset` and `positioning.scale` set the head anchor.
- `layers[]` and recursive `children[]` are traversed.
- Each billboard primitive contributes its `size`, `position`, `scale`, and X/Y/Z rotation.
- Parent transforms are composed before a primitive is emitted.
- PNG non-transparent pixels are sampled once for the particle color.
- All primitives share one definition-level bounding-box scale, preserving relative proportions.
- Particle rings are a server-side approximation. PNG alpha contours, mesh triangles, shader glow, startup/shutdown animation, and physics cannot be reproduced by Bukkit particles.

## Audited special cases

- Multi-PNG definitions are retained as separate primitive layers; they are not collapsed to one arbitrary color.
- `gehenna:hina` contains 29 texture references and 30 child nodes.
- `trinity:mika` contains 126 billboard texture primitives, 134 child nodes, and mesh-bake markers. Its primitives are transformed recursively and rendered under a strict particle budget; it is still an approximation of the original 3D mesh.
- The Individual reference pack contains aliases/pack names that do not equal the JSON ID. For example, the `Shimiko` pack contains `assets/trinity/halo_definitions/halo.json`; the plugin uses the JSON ID `trinity:halo`.

## Validation result

- Presets: 72
- Missing definitions: 0
- Presets without texture references: 0
- Presets with billboard primitives: 71
- Definitions with mesh markers: 1 (`trinity:mika`)
