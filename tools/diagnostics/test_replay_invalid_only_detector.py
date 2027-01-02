import io
import unittest
import numpy as np
from PIL import Image

from tools.diagnostics.replay_invalid_only_detector import preprocess, prefix_graph


class RecordedDetectorContractTest(unittest.TestCase):
    def payload(self,size,fmt):
        out=io.BytesIO()
        Image.new("RGB",size,(10,20,30)).save(out,format=fmt)
        return out.getvalue()

    def test_linux_preprocess_shape_and_bgr(self):
        x=preprocess(self.payload((1600,720),"JPEG"))
        self.assertEqual((1,3,480,1088),x.shape)
        self.assertEqual(np.float32,x.dtype)
        self.assertTrue(np.isfinite(x).all())
        self.assertTrue(x.flags.c_contiguous)
        # BGR channel 0 must carry the blue test color; compression may shift it slightly.
        self.assertAlmostEqual((30/255-.485)/.229,float(x[0,0,20,20]),delta=.02)

    def test_reject_wrong_dimensions_type_and_model(self):
        for size,fmt in [((1280,576),"JPEG"),((1600,720),"PNG")]:
            with self.assertRaises(ValueError):
                preprocess(self.payload(size,fmt))
        with self.assertRaises(ValueError):
            prefix_graph(b"bad model")
