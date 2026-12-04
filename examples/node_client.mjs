#!/usr/bin/env node
/**
 * Call a running standalone engine HTTP service from Node.js.
 *
 *   node examples/node_client.mjs data/samples/images/sample_03.jpg
 *   node examples/node_client.mjs sample.jpg --url http://127.0.0.1:8090 --models accuracy
 *
 * Requires Node.js 18+ (built-in fetch, FormData, and Blob). The engine can be
 * either the one-file executable or the Python module:
 *
 *   dist/saudiplate-engine.exe serve --port 8090
 *   python -m saudiplate_engine serve --port 8090
 */
import { readFile } from "node:fs/promises";
import { basename } from "node:path";

function usage() {
  console.error(
    "usage: node examples/node_client.mjs IMAGE [--url URL] [--models production|accuracy] [--assume-plate-crop]",
  );
  process.exit(2);
}

function parseArgs(argv) {
  const options = {
    image: null,
    url: "http://127.0.0.1:8090",
    models: null,
    assumePlateCrop: false,
  };

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === "--url") {
      options.url = argv[++i];
    } else if (arg === "--models") {
      options.models = argv[++i];
    } else if (arg === "--assume-plate-crop") {
      options.assumePlateCrop = true;
    } else if (arg.startsWith("--")) {
      usage();
    } else if (options.image === null) {
      options.image = arg;
    } else {
      usage();
    }
  }

  if (!options.image || !options.url) usage();
  return options;
}

async function main() {
  const options = parseArgs(process.argv.slice(2));
  const bytes = await readFile(options.image);
  const form = new FormData();
  form.append(
    "file",
    new Blob([bytes], { type: "application/octet-stream" }),
    basename(options.image),
  );

  const query = new URLSearchParams();
  if (options.models) query.set("models", options.models);
  if (options.assumePlateCrop) query.set("assume_plate_crop", "1");

  const url = new URL("/read", options.url);
  url.search = query.toString();

  const response = await fetch(url, { method: "POST", body: form });
  const text = await response.text();

  if (!response.ok) {
    console.error(`HTTP ${response.status}: ${text}`);
    process.exit(1);
  }

  console.log(JSON.stringify(JSON.parse(text), null, 2));
}

main().catch((error) => {
  console.error(error instanceof Error ? error.message : String(error));
  process.exit(1);
});
