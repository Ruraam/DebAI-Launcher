import { readFileSync, writeFileSync } from "node:fs";

const [kotlinPath, outPath] = process.argv.slice(2);
const source = readFileSync(kotlinPath, "utf8");
const marker = "internal val BTOP_WRAPPER =";
const start = source.indexOf(marker);
if (start < 0) throw new Error("BTOP_WRAPPER not found in " + kotlinPath);
const open = source.indexOf('"""', start);
const close = source.indexOf('""".trimIndent()', open);
if (open < 0 || close < 0) throw new Error("BTOP_WRAPPER string not terminated");
const body = source.slice(open + 3, close);
const dollar = String.fromCharCode(36);
const needle = dollar + "{'" + dollar + "'}";
const lines = body.replaceAll(needle, dollar).split("\n").map((l) => (l.startsWith("    ") ? l.slice(4) : l));
while (lines.length && lines[0] === "") lines.shift();
while (lines.length && lines[lines.length - 1] === "") lines.pop();
writeFileSync(outPath, lines.join("\n") + "\n");
