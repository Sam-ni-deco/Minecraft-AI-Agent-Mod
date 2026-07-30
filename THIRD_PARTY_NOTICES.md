# Third-party notices

## Baritone

The navigation design in this project was informed by the pathing model in
[cabaletta/baritone](https://github.com/cabaletta/baritone), including:

- A* ranking by accumulated movement cost plus a goal heuristic.
- Tracking a useful best-so-far route when a full route cannot be completed.
- Executing long routes as segments and recalculating after world state changes.
- Treating unloaded chunks and unsafe movements as path boundaries.

The implementation under `platform/navigation-api` is an independent adapter
written for this project's `PathWorld` abstraction. It does not bundle or link
the Baritone Mod and does not import `baritone.*`.

Baritone is copyright its contributors and is distributed under the
[GNU Lesser General Public License v3.0 or later](https://github.com/cabaletta/baritone/blob/1.19.4/LICENSE).
