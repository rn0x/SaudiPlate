# Legal and responsible use

> This is a practical summary, not legal advice. Consult a qualified lawyer for your jurisdiction and use case.

## Software license

SaudiPlate code, documentation, and the released model weights are distributed under the **GNU Affero General Public License, version 3.0 (AGPL-3.0-only)**. See [`LICENSE`](../LICENSE).

The AGPL requires that if you modify the program and let users interact with it over a network, you offer those users the corresponding source code. Distributing binaries or model bundles also carries source and notice obligations. This includes the standalone `saudiplate-engine` executable, which embeds CPython, ONNX Runtime, OpenCV, NumPy, and the models. Read the full license; it controls.

## Why AGPL

The production detectors descend from the Ultralytics YOLOv8 lineage, which is AGPL-3.0. The project therefore uses AGPL-3.0 rather than a permissive license. If you need a non-AGPL deployment, you must obtain an appropriate commercial license from Ultralytics and review every dependency and model file.

## Model weights

The released ONNX and PyTorch weights are part of this project and are distributed under AGPL-3.0. Do not represent them as a separately licensed proprietary model. If you fine-tune and distribute a derivative, keep the license and notices, and document the training data and changes.

## Data is not AGPL

The full training data under `data/full/` and the real sample images under `data/samples/` are **not** relicensed under the AGPL. They contain real marketplace photographs, vehicle images, and plate numbers. Their presence in the local project does not grant redistribution rights.

Before publishing or sharing any image, crop, label, metadata row, or derived dataset:

- confirm you have the right to use and redistribute it;
- consider copyright and database rights;
- remove or minimize personal data;
- honor takedown requests;
- check marketplace terms;
- check data-protection and surveillance law.

## Privacy

A plate number can identify a vehicle and, indirectly, a person. Treat readings, crops, timestamps, and locations as potentially personal data.

Good practice:

- collect the minimum needed;
- set retention limits;
- encrypt at rest and in transit;
- restrict access;
- log access;
- provide a deletion/takedown path;
- avoid publishing raw plates in reports without consent;
- do not combine plate data with identity data without a lawful basis.

Saudi Arabia's Personal Data Protection Law (PDPL) and other national laws may apply. If you process data about people in other countries, GDPR or local equivalents may also apply. This project does not determine your lawful basis.

## Surveillance and camera use

Plate recognition can enable tracking. Do not use it for:

- mass surveillance,
- stalking or harassment,
- discriminatory enforcement,
- unauthorized access control,
- monitoring people without notice/consent where required,
- circumventing privacy safeguards.

Camera installation, signage, retention, and access may be regulated. Obtain permits and approvals where required.

## Automated decisions

Do not make consequential decisions (access denial, penalty, enforcement, billing, employment) solely from a plate reading. Provide human review, an appeal path, and a way to correct errors. The model can be wrong confidently.

## Accuracy claims

Be precise:

- state the model bundle and thresholds;
- state the split and image count;
- report full-scene all-image and parse-valid numbers;
- say whether the reference is human-reviewed or pseudo-GT;
- do not quote the best number without context;
- do not imply legal-grade accuracy.

## Third-party services and trademarks

Ultralytics, ONNX Runtime, OpenCV, FastAPI, Python, PyInstaller, and other names belong to their owners. See [third-party notices](third_party_notices.md). No endorsement is implied.

## No warranty

The software and models are provided “as is”, without warranty of any kind. The authors are not liable for unlawful use, inaccurate readings, data loss, or decisions made from model output.

## Export and sanctions

You are responsible for complying with applicable export-control and sanctions rules when redistributing software or models.
