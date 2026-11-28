"""설치 파일/바로가기 아이콘 생성 (앱 아이콘과 같은 모양: 분홍 배경 + 위 화살표)"""
import sys
from PIL import Image, ImageDraw

S = 256
img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(img)
d.rounded_rectangle([8, 8, S - 8, S - 8], radius=56, fill=(255, 61, 110, 255))
d.polygon([(128, 48), (186, 124), (150, 124), (150, 170), (106, 170), (106, 124), (70, 124)], fill=(255, 255, 255, 255))
d.rounded_rectangle([82, 188, 174, 214], radius=10, fill=(255, 255, 255, 170))
img.save(sys.argv[1], sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
