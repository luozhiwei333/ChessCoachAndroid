import base64
import unittest

from fastapi import HTTPException
from app import _image_data_url

class ImagePayloadTests(unittest.TestCase):
    def test_accepts_jpeg_with_signature(self):
        raw = b"\xff\xd8\xff\xe0test"
        encoded = base64.b64encode(raw).decode("ascii")
        result = _image_data_url({"mimeType": "image/jpeg", "imageBase64": encoded})
        self.assertTrue(result.startswith("data:image/jpeg;base64,"))

    def test_rejects_invalid_base64(self):
        with self.assertRaises(HTTPException) as context:
            _image_data_url({"mimeType": "image/jpeg", "imageBase64": "%%%"})
        self.assertEqual(context.exception.status_code, 422)

    def test_rejects_mime_signature_mismatch(self):
        encoded = base64.b64encode(b"not-a-png").decode("ascii")
        with self.assertRaises(HTTPException) as context:
            _image_data_url({"mimeType": "image/png", "imageBase64": encoded})
        self.assertEqual(context.exception.status_code, 422)

if __name__ == "__main__":
    unittest.main()
