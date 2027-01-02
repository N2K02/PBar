import unittest
import struct
from unittest.mock import patch
from reliability import assert_quit, quickstep_wait_node
from reliability import parse_pss, parse_start, validate_layout, service_records, app_card_title_node, owned_palette_ready


class ReliabilityTests(unittest.TestCase):
    def test_startup_measures_report_missing(self):
        self.assertEqual(parse_start("TotalTime: 123\nWaitTime: 150\n"), {"TotalTime": 123, "WaitTime": 150})
        self.assertEqual(parse_start("Warning"), {"TotalTime": None, "WaitTime": None})
        self.assertEqual(parse_pss("TOTAL PSS: 12,345"), 12345)
        self.assertEqual(parse_pss(" TOTAL 999 3 4"), 999)
        self.assertIsNone(parse_pss("not running"))

    def test_layout_requires_visible_app_labels(self):
        png = b"\x89PNG\r\n\x1a\n" + b"\x00" * 8 + struct.pack(">II", 100, 200)
        xml = '<hierarchy><node package="app" text="Home" bounds="[0,0][100,40]"/></hierarchy>'
        self.assertEqual(validate_layout(xml, png, "app", ["Home"]), (100, 200))
        with self.assertRaises(AssertionError):
            validate_layout(xml, png, "other", ["Home"])
        with self.assertRaises(AssertionError):
            validate_layout(xml.replace("100,40", "101,40"), png, "app", ["Home"])

    def test_title_aligned_once_excludes_bottom_navigation(self):
        png = b"\x89PNG\r\n\x1a\n" + b"\x00" * 8 + struct.pack(">II", 100, 200)
        xml = ('<hierarchy><node package="app" text="Home" bounds="[0,0][40,20]"/>'
               '<node package="app" text="Radio" bounds="[60,0][100,20]"/>'
               '<node package="app" text="Home" bounds="[0,170][40,190]"/></hierarchy>')
        validate_layout(xml, png, "app", ["Home"], ("Home", "Radio"))
        with self.assertRaises(AssertionError):
            validate_layout(xml.replace("[60,0][100,20]", "[0,30][40,50]"), png, "app", ["Home"], ("Home", "Radio"))

    def test_services_do_not_match_os_managed_listener_or_intent(self):
        value = "ServiceRecord{1 app/.PlaybackService}\nServiceRecord{2 app/.Listener}\nintent={cmp=app/.Other}"
        self.assertEqual(service_records(lambda _: value, "app", ("PlaybackService", "Other")),
                         ["ServiceRecord{1 app/.PlaybackService}"])

    def test_quit_rejects_late_restart(self):
        checks = 0
        def shell(command, **kwargs):
            nonlocal checks
            if "dumpsys window" in command:
                return ""
            checks += 1
            return "" if checks == 1 else "ServiceRecord{1 app/.PlaybackService}"
        with patch("reliability.time.sleep"):
            with self.assertRaisesRegex(AssertionError, "did not stay stopped"):
                assert_quit(shell, "app", ("PlaybackService",))

    def test_only_recover_known_launcher_dialog(self):
        wait = {"text": "Wait", "bounds": "[10,10][20,20]"}
        self.assertEqual(quickstep_wait_node([{"text": "Quickstep isn't responding"}, wait]), wait)
        self.assertIsNone(quickstep_wait_node([{"text": "PBar isn't responding"}, wait]))
        self.assertIsNone(quickstep_wait_node([{"text": "Quickstep isn't responding"}, {"text": "PBar isn't responding"}, wait]))
        self.assertIsNone(quickstep_wait_node([{"text": "Quickstep isn't responding"}]))


    def test_palette_screen_requires_actual_unobscured_resumed_owner(self):
        activity="  topResumedActivity=ActivityRecord{abc u0 app/.Main t1}"
        nodes=[{"package":"app","text":"Home"}]
        self.assertTrue(owned_palette_ready(nodes,activity,"app"))
        self.assertFalse(owned_palette_ready(nodes,activity.replace("app/","app.other/"),"app"))
        self.assertFalse(owned_palette_ready(nodes,activity.replace("topResumedActivity","mLastPausedActivity"),"app"))
        self.assertFalse(owned_palette_ready(nodes+[{"text":"Quickstep isn't responding"}],activity,"app"))
        self.assertFalse(owned_palette_ready([{"package":"other"}],activity,"app"))

    def test_app_card_never_matches_typed_search_text_or_ime(self):
        import xml.etree.ElementTree as ET
        root = ET.fromstring(
            '<hierarchy><node package="app" clickable="true" enabled="true">'
            '<node package="app" class="android.widget.EditText" text="Probe" enabled="true" bounds="[0,0][100,50]"/>'
            '</node><node package="ime" class="android.widget.TextView" clickable="true" enabled="true" text="Probe" bounds="[0,100][100,150]"/>'
            '</hierarchy>')
        self.assertIsNone(app_card_title_node(list(root.iter("node")), "app", "Probe"))
        card = ET.fromstring(
            '<node package="app" clickable="true" enabled="true"><node package="app" class="android.widget.TextView" '
            'text="Probe" enabled="true" bounds="[10,60][90,90]"/></node>')
        root.append(card)
        self.assertIs(app_card_title_node(list(root.iter("node")), "app", "Probe"), card[0])
        root.append(ET.fromstring(ET.tostring(card)))
        self.assertIsNone(app_card_title_node(list(root.iter("node")), "app", "Probe"))


class NeutralScreenshotTests(unittest.TestCase):
    def test_pixel_reader_checks_real_png_filter_types(self):
        import struct,zlib
        from neutral_screenshot import sample_png,validate_palette_samples,paeth
        width,height=40,100
        def chunk(tag,body):
            return struct.pack(">I",len(body))+tag+body+struct.pack(">I",zlib.crc32(tag+body))
        previous=bytes(width*3)
        filtered=bytearray()
        for y in range(height):
            color=23 if y<12 or y>=86 else 28
            row=bytes(v for x in range(width) for v in ([16]*3 if 12<=y<85 and x<15 else [color]*3))
            kind=y%5
            filtered.append(kind)
            for x,v in enumerate(row):
                a=row[x-3] if x>=3 else 0
                b=previous[x]
                c=previous[x-3] if x>=3 else 0
                pred=(0,a,b,(a+b)//2,paeth(a,b,c))[kind]
                filtered.append((v-pred)&255)
            previous=row
        header=struct.pack(">IIBBBBB",width,height,8,2,0,0,0)
        png=b"\x89PNG\r\n\x1a\n"+chunk(b"IHDR",header)+chunk(b"IDAT",zlib.compress(filtered))+chunk(b"IEND",b"")
        result=validate_palette_samples(sample_png(png))
        self.assertGreater(result["root_fraction"],.3)
        self.assertGreater(result["group_fraction"],.5)

    def test_neutral_groups_and_small_status_colors(self):
        from collections import Counter
        from neutral_screenshot import validate_palette_samples
        samples = {
            "header": Counter({(23,23,23):90,(244,244,244):8,(24,169,91):2}),
            "body": Counter({(16,16,16):55,(28,28,28):32,(244,244,244):10,(24,169,91):3}),
            "navigation": Counter({(32,32,32):51,(41,41,41):40,(54,54,54):4,(244,244,244):5}),
        }
        self.assertGreater(validate_palette_samples(samples)["root_fraction"],.5)
        body_scrim={k:v.copy() for k,v in samples.items()}
        body_scrim["body"]=Counter({(41,41,41):90,(16,16,16):10})
        with self.assertRaises(AssertionError):
            validate_palette_samples(body_scrim)
        for band in samples:
            changed={k:v.copy() for k,v in samples.items()}
            changed[band]=Counter({(13,17,31):90,(244,244,244):10})
            with self.assertRaises(AssertionError):
                validate_palette_samples(changed)

    def test_reject_broad_color_and_missing_card(self):
        from collections import Counter
        from neutral_screenshot import validate_palette_samples
        base={"header":Counter({(23,23,23):100}),"body":Counter({(16,16,16):95,(28,28,28):5}),
              "navigation":Counter({(32,32,32):100})}
        self.assertEqual(validate_palette_samples(base)["group_fraction"],.05)
        base["body"]=Counter({(16,16,16):65,(28,28,28):20,(48,92,166):15})
        with self.assertRaises(AssertionError):
            validate_palette_samples(base)
        base["body"]=Counter({(16,16,16):100})
        with self.assertRaises(AssertionError):
            validate_palette_samples(base)
