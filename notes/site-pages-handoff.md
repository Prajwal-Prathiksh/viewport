# Handoff: Viewport's web page now lives in this repository

Viewport's web page is served at https://prajwal-prathiksh.github.io/viewport/ from this repository:

- `site/` holds the page exactly as it was published from the website repository
  (`Prajwal-Prathiksh.github.io`, folder `public/viewport/`): `index.html`, `style.css`, `demo.js`,
  `nowplaying.js`, and `assets/`, `fonts/`, `shaders/`, `screenshots/`, `wallpapers/`. Every path in it is
  relative, so it works at any URL.
- `.github/workflows/pages.yml` publishes `site/` as it is to GitHub Pages whenever `site/` or the workflow
  changes on `main`. There is no build step.
- `.gitignore` lets `site/assets/*.png` through (the favicon and the 96 px mark); every other PNG stays
  ignored as before.
- The website repository no longer has a copy. It only links here from its About page. Everything about the
  page is now this repository's job.

## Tasks for the agent working in this repository

Do these as ordinary changes to this repository, verified and reviewed the way AGENTS.md says. The page works
as it is, so none of these blocks anything.

1. **Bring the page up to date with release 2.0.** The hero's download button still says "Download v1.5"
   (`site/index.html`, the `btn primary` link). Check every version number, feature description, screen and
   install step against the current README and CHANGELOG.
2. **Share screenshots with the README instead of keeping a second set.** `site/screenshots/` is a separate
   set of JPEGs of many of the same screens as `docs/screenshots/`. Either point the page at the same pictures (Pages
   serves only `site/`, so copy them in at deploy time in `pages.yml`, or move the shared set under `site/`
   and point the README there), so one set is reviewed and updated. Keep the walkthrough video and its
   poster. The same privacy rule as `docs/screenshots/` applies to every picture the page shows: nothing
   that identifies the TV, the owner, places or people.
3. **Follow this repository's conventions in `site/`:** module comments at the top of `demo.js` and
   `nowplaying.js` saying what they do, and any formatting or lint rules AGENTS.md sets for web files. If
   the CI checks should cover `site/` (for example the shaders in `site/shaders/`, which mirror the
   launcher's), add that.
4. **Keep the page in step with the app from now on.** When a change alters what the page shows or says
   (screens, features, install steps, the Now playing scene's shaders), update `site/` in the same change.
   Consider a line in AGENTS.md saying so.
5. **Do not rename the repository or move the page out of `site/` without updating `pages.yml`.** The URL
   `/viewport/` comes from the repository's name, and the website links to it.

Delete this file once the tasks are done.
