# Installed Add-on Drag Reordering

## Goal

Allow users to reorder installed add-ons by dragging their rows instead of relying on separate move-up and move-down buttons.

## Scope

- Android phones and tablets, using the existing Compose Multiplatform screen.
- Keep the existing add-on list order as the persisted and synchronized order.
- Use the repository's already-pinned `sh.calvin.reorderable:reorderable:3.0.0` dependency.
- Preserve enable/disable, refresh, configure, delete, profile ownership, and synchronization behavior.
- Keep the current parent `NuvioScreen` scrolling model; do not introduce a nested scroll container.
- Do not include built-in Usenet row ordering; that remains dependent on the separate Usenet integration PR.

## Interaction

- Each installed add-on row gets a dedicated accessible drag handle.
- Dragging reorders the list; settling a drag calls the existing `AddonRepository.moveAddon(fromIndex, toIndex)` path.
- Keep all existing row actions and confirmation behavior unchanged.
- Use the library's built-in haptic feedback/drag behavior where available.

## Constraints

- No dependency upgrades or new dependencies.
- No changes to add-on networking, profile gating, storage format, or sync protocol.
- Invalid or no-op move indices must leave the list unchanged.
- The implementation must preserve stable identity by using each add-on's manifest URL as its reorder key.
