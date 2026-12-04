import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.File;

public class PaginasFrag {
    public static void main(String[] args) throws Exception {
        try (PDDocument doc = PDDocument.load(new File("/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf"))) {
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                final int pagina = i;
                PDPage paginaObj = doc.getPage(i);
                float altoPagina = (float) paginaObj.getMediaBox().getHeight();
                final int[] count = {0};
                final float[] minY = {9999};
                final float[] maxY = {0};
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void processTextPosition(TextPosition position) {
                        String texto = position.getUnicode();
                        if (texto != null && !texto.trim().isEmpty()) {
                            count[0]++;
                            float y = altoPagina - (float) position.getY();
                            if (y < minY[0]) minY[0] = y;
                            if (y > maxY[0]) maxY[0] = y;
                        }
                    }
                };
                stripper.setStartPage(pagina + 1);
                stripper.setEndPage(pagina + 1);
                stripper.getText(doc);
                System.out.printf("Pagina %d: fragmentos=%d, Y_min=%.1f, Y_max=%.1f, rango_Y=%.1f%n",
                    pagina+1, count[0], minY[0], maxY[0], maxY[0]-minY[0]);
            }
        }
    }
}
