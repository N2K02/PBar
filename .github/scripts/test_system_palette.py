import unittest
import struct
import zlib
from pathlib import Path
from tempfile import TemporaryDirectory
from collections import Counter
from neutral_screenshot import validate_palette_samples, parse_overlay_color, composite_progress, parse_max_overlay_opacity, assert_actual_progress_role

class SystemPaletteRegressionTest(unittest.TestCase):
    def test_android_lookup_is_strict(self):
        self.assertEqual((171,205,239),parse_overlay_color("#ffabcdef"))
        self.assertEqual((16,16,16),parse_overlay_color("0xff101010"))
        self.assertEqual((171,205,239),parse_overlay_color("@17170499 -> #ffabcdef"))
        self.assertEqual((16,16,16),parse_overlay_color("@2131165317 -> #ff101010"))
        for bad in ("@android:color/system_primary_dark","0x01060100","#88abcdef","#abc","garbage","@17170499","@17170499 -> #88abcdef","@17170499 -> #ffabcdef\n#ff101010","garbage -> #ffabcdef"):
            with self.assertRaises(AssertionError): parse_overlay_color(bad)
    def test_composited_real_top_overlay(self):
        self.assertEqual(.8, parse_max_overlay_opacity("null"))
        self.assertEqual(.75, parse_max_overlay_opacity(".75"))
        for bad in ("nan", "inf", "0", "-1", "1.1", "bad"):
            with self.assertRaises(AssertionError): parse_max_overlay_opacity(bad)
        roles = {"primary": (73,93,146), "background": (250,248,255)}
        blend = composite_progress(roles["primary"], roles["background"], .8)
        self.assertEqual((108,124,168), blend)
        def png(color, fill_width=50, top=0, backdrop=roles["background"]):
            w,h=100,800
            rows=[]
            for y in range(h):
                row = bytes(color)*fill_width + bytes(backdrop)*(w-fill_width) if top<=y<top+3 else bytes(backdrop)*w
                rows.append(b"\x00"+row)
            def chunk(kind,data):
                return struct.pack(">I",len(data))+kind+data+struct.pack(">I",zlib.crc32(kind+data))
            return b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",struct.pack(">IIBBBBB",w,h,8,2,0,0,0))+chunk(b"IDAT",zlib.compress(b"".join(rows)))+chunk(b"IEND",b"")
        with TemporaryDirectory() as d:
            image=Path(d)/"actual.png"
            image.write_bytes(png(blend))
            assert_actual_progress_role(image,roles,.8)
            dark={"primary":(169,189,249), "background":(16,16,16)}
            dark_blend=composite_progress(dark["primary"], (23,23,23), .8)
            image.write_bytes(png(dark_blend,backdrop=(23,23,23)))
            assert_actual_progress_role(image,dark,.8)
            for bad in (png(roles["primary"]),png(blend,fill_width=5),png(blend,top=40),png(blend,backdrop=(255,255,255))):
                image.write_bytes(bad)
                with self.assertRaises(AssertionError): assert_actual_progress_role(image,roles,.8)

    def test_only_exact_bounded_selected_controls_are_allowed(self):
        role=(115,84,160)
        platform={"primary":(185,166,236),"selected":role}
        base={"header":Counter({(23,23,23):95,(230,230,230):5}),
              "body":Counter({(16,16,16):60,(28,28,28):30,(230,230,230):10}),
              "navigation":Counter({(32,32,32):80,role:15,(230,230,230):5})}
        validate_palette_samples(base,platform=platform)
        with self.assertRaises(AssertionError): validate_palette_samples(base)
        unknown=base.copy();unknown["navigation"]=Counter({(32,32,32):80,(116,84,160):15,(230,230,230):5})
        with self.assertRaises(AssertionError): validate_palette_samples(unknown,platform=platform)
        oversize=base.copy();oversize["navigation"]=Counter({(32,32,32):70,role:25,(230,230,230):5})
        with self.assertRaises(AssertionError): validate_palette_samples(oversize,platform=platform)
        tinted=base.copy();tinted["body"]=Counter({role:60,(28,28,28):30,(16,16,16):10})
        with self.assertRaises(AssertionError): validate_palette_samples(tinted,platform=platform)
if __name__=="__main__": unittest.main()
