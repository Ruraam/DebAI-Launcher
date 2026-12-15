#!/usr/bin/env node
// Regenerates app/src/main/assets/debian-swirl.svg from the official Debian
// open-use logo without the label, kept verbatim in
// app/src/main/assets/licenses/debian-openlogo-nd.svg (source:
// https://www.debian.org/logos/openlogo-nd.svg, SHA-256
// 89a3ca1a1bc91610edcc637457e7275a159309f4621829b2a0170e28970cac20).
// Copyright (c) 1999 Software in the Public Interest, Inc.; the swirl was
// created by Raul Silva. The logo is under LGPL-3.0-or-later or
// CC-BY-SA-3.0; see docs/ANDROID-TIME.md.
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const root = join(dirname(fileURLToPath(import.meta.url)), "..");
const raw = readFileSync(join(root, "app/src/main/assets/licenses/debian-openlogo-nd.svg"), "utf8");
const viewBox = raw.match(/viewBox="([^"]+)"/)?.[1];
if (!viewBox) throw new Error("no viewBox in the official SVG");
const paths = [...raw.matchAll(/<path[^>]*\sd="([^"]+)"/g)].map((m) => m[1].replace(/\s+/g, " ").trim());
if (paths.length === 0) throw new Error("no paths in the official SVG");
const out =
  `<!-- Debian open use logo, swirl only, paths verbatim from openlogo-nd.svg (https://www.debian.org/logos/); tool markup stripped by scripts/debian-logo.mjs. Copyright (c) 1999 Software in the Public Interest, Inc.; swirl by Raul Silva. LGPL-3.0-or-later or CC-BY-SA-3.0. -->\n` +
  `<svg xmlns="http://www.w3.org/2000/svg" viewBox="${viewBox}">\n` +
  paths.map((d) => `<path d="${d}"/>\n`).join("") +
  `</svg>\n`;
writeFileSync(join(root, "app/src/main/assets/debian-swirl.svg"), out);
console.log(`wrote app/src/main/assets/debian-swirl.svg (${paths.length} paths, viewBox ${viewBox})`);
