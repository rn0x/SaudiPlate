# Examples

Run these from the project root.

| Script | Purpose |
|---|---|
| `read_image.py` | One image → JSON |
| `batch.py` | Folder → compact table |
| `api_client.py` | POST to a running service |
| `node_client.mjs` | POST to a running engine service from Node.js |
| `video.py` | Read a video and write an annotated MP4 |

```powershell
python examples\read_image.py data\samples\images\sample_03.jpg
python examples\batch.py data\samples\images
python examples\video.py --input data\samples\video\street_clip.mp4 --output runs\demo.mp4 --every 2
python scripts\make_video_example.py --input data\samples\video\street_clip.mp4
```

API client:

```powershell
pip install httpx
python examples\api_client.py data\samples\images\sample_03.jpg
```

Standalone engine service from Node.js 18+ (no npm packages):

```powershell
dist\saudiplate-engine.exe serve --port 8090
node examples\node_client.mjs data\samples\images\sample_03.jpg
node examples\node_client.mjs data\samples\images\sample_03.jpg --models accuracy
```

See [`docs/engine.md`](../docs/engine.md) for the standalone executable and its
HTTP contract.

The examples insert the project root into `sys.path` so they do not accidentally import another copy of `saudi_plate`.
