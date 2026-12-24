from PIL import Image,ImageDraw,ImageFont
import itertools
out=open('art.h','w')
for n in range(16):
 im=Image.new('RGB',(1280,800) if not n else (200,84),'#0c1523')
 d=ImageDraw.Draw(im)
 def t(x,y,s,size,c='#eff6ff'):
  d.text((x,y),s,font=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf',size),fill=c,anchor='lm')
 mint='#53e6bd'
 if n:t(0,42,'%02d s'%n,56,mint)
 else:
  t(70,80,'Monitor agentów',48);t(73,147,'DEMO    /    DANE PRZYKŁADOWE',21,mint)
  for i,(name,status,c) in enumerate([('Codex','Pracuje',mint),('Claude Code','Czeka na zgodę','#ffca73'),('Ollama','Gotowy','#8dafff')]):
   y=205+i*145
   d.rounded_rectangle((70,y,1210,y+124),22,'#18273b')
   d.ellipse((110,y+50,134,y+74),c)
   t(165,y+62,name,34);t(650,y+62,status,29,c)
   for j in range(16):
    h=6+(j*13+i*5)%24
    d.rounded_rectangle((994+j*11,y+62-h,999+j*11,y+62+h),2,c)
  t(70,681,'TEST EKRANU    /    GT-P7500',20,'#9dacbf')
  im.save('panel.png')
 print('static const unsigned a%d[]={'%n,file=out)
 for (r,g,b),group in itertools.groupby(im.getdata()):
  print('%d,0xff%02x%02x%02x,'%(len(list(group)),b,g,r),file=out)
 print('};',file=out)
print('static const unsigned *art[]={'+','.join('a%d'%i for i in range(16))+'};',file=out)
