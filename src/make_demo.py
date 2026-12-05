from reportlab.lib.pagesizes import A5
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.platypus import SimpleDocTemplate, Paragraph, Spacer, PageBreak
from reportlab.lib.styles import ParagraphStyle
from reportlab.lib.enums import TA_JUSTIFY, TA_CENTER
from reportlab.lib.units import mm
import sys

F = "/usr/share/fonts/truetype/dejavu/"
pdfmetrics.registerFont(TTFont("Serif", F + "DejaVuSerif.ttf"))
pdfmetrics.registerFont(TTFont("SerifB", F + "DejaVuSerif-Bold.ttf"))
pdfmetrics.registerFont(TTFont("SerifI", F + "DejaVuSerif-Italic.ttf"))

body = ParagraphStyle("b", fontName="Serif", fontSize=10.5, leading=16, alignment=TA_JUSTIFY, firstLineIndent=14, spaceAfter=4)
h1 = ParagraphStyle("h1", fontName="SerifB", fontSize=22, leading=28, alignment=TA_CENTER, spaceAfter=6)
sub = ParagraphStyle("s", fontName="SerifI", fontSize=11, leading=16, alignment=TA_CENTER)
h2 = ParagraphStyle("h2", fontName="SerifB", fontSize=14, leading=20, spaceBefore=6, spaceAfter=10)

chapters = [
 ("I. Kenarda Kalan Satırlar", [
  "Bir kitabı ilk kez açtığımızda elimizde yalnızca kağıt ve mürekkep vardır. Kitap, onu okuyan kişinin dikkatiyle canlanır; her okur aynı sayfadan başka bir cümleyi alıp cebine koyar.",
  "Bazı cümleler gözümüzün önünden akıp gider, bazılarıysa durmamızı ister. O durma anı okumanın asıl kalbidir. Kalemi alırız, satırın altını çizeriz ve o çizgi artık yalnızca yazarın değil, bizim de imzamızı taşır.",
  "Altı çizilmiş bir cümle, okurun kitaba bıraktığı küçük bir ayak izidir. Yıllar sonra aynı sayfaya döndüğümüzde, o izin bize kim olduğumuzu hatırlattığını görürüz.",
  "Kenar notları ise bir sohbetin yarısıdır. Yazar konuşur, biz cevap veririz. Bazen itiraz ederiz, bazen bir soru işareti bırakırız, bazen de yalnızca tek bir kelime yazarız: evet.",
  "İyi bir okur, kitabı bitirdiğinde onu kapatmaz; içinde taşımaya devam eder. Bu yüzden notlar önemlidir. Notlar, kitabın bizde kalan kısmının haritasıdır.",
 ]),
 ("II. Yavaş Okumanın Övgüsü", [
  "Hızın her şeyi ölçtüğü bir çağda yavaş okumak küçük bir başkaldırıdır. Bir paragrafı iki kez okumak, bir kelimenin üzerinde beklemek, bir cümleyi sesli tekrarlamak zaman kaybı değil, zamanın kendisini geri kazanmaktır.",
  "Okumak bir yarış değildir. Bitirilen sayfa sayısı değil, içimizde açılan kapıların sayısı önemlidir.",
  "Yavaş okuyan kişi, metnin sessizliklerini de duyar. Virgüllerin arasındaki nefesi, bölüm sonlarındaki boşluğu, yazarın söylemeyip bize bıraktığı şeyleri fark eder.",
  "Kimi zaman bir kitabın en değerli cümlesi, tek başına okunduğunda sıradan görünür. Onu değerli kılan, kendi hayatımızdaki bir anla buluşmasıdır. Bu buluşmayı yakalamak için acele etmemek gerekir.",
  "Bir sayfayı katlamak, bir köşeye tarih düşmek, bir satıra ışık tutmak... Bunların hepsi kitabı yaşayan bir nesneye dönüştürür.",
 ]),
 ("III. Paylaşılan Cümleler", [
  "Sevdiğimiz bir cümleyi başkasına göstermek, ona bir pencere açmaktır. Belki o kişi kitabı hiç okumayacak, ama o pencereden baktığında bizim gördüğümüz manzaranın bir parçasını görecektir.",
  "Eskiden okurlar beğendikleri satırları defterlere yazar, mektuplarına eklerdi. Bugün aynı cümleler bir ekran görüntüsüyle, küçük bir kartla, bir mesajla yolculuğa çıkıyor. Araç değişti, ama paylaşma arzusu aynı kaldı.",
  "Bir alıntıyı paylaşırken onu nereden aldığımızı da söylemek, yazara duyulan saygının en sade biçimidir. Cümle kendi evinden çıkar, ama adresini yanında taşır.",
  "Paylaşılan her cümle, kitabın kapağını başka biri için de aralar. Ve belki bir gün, o kişi aynı satırın altını kendi kalemiyle çizer.",
  "Okumak yalnız yapılan bir iştir; ama okuduğunu anlatmak, insanları birbirine bağlayan en eski köprülerden biridir.",
 ]),
]

def on_page(c, d):
    c.saveState()
    c.setFont("Serif", 8)
    c.setFillGray(0.45)
    c.drawCentredString(A5[0] / 2, 12 * mm, str(d.page))
    c.restoreState()

def main(out):
    doc = SimpleDocTemplate(out, pagesize=A5, leftMargin=18 * mm, rightMargin=18 * mm, topMargin=20 * mm, bottomMargin=22 * mm,
                            title="Kenarda Kalan Satırlar", author="Okuma Odası örnek kitabı")
    s = [Spacer(1, 50 * mm), Paragraph("Kenarda Kalan Satırlar", h1), Paragraph("Okuma, not alma ve paylaşma üzerine kısa bir deneme", sub),
         Spacer(1, 30 * mm), Paragraph("Okuma Odası örnek kitabı", sub), PageBreak()]
    for i, (t, ps) in enumerate(chapters):
        s.append(Paragraph(t, h2))
        for p in ps:
            s.append(Paragraph(p, body))
        if i < len(chapters) - 1:
            s.append(PageBreak())
    doc.build(s, onFirstPage=lambda c, d: None, onLaterPages=on_page)

main(sys.argv[1])
