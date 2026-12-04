import org.apache.pdfbox.pdmodel.PDDocument;
import java.io.File;

public class PaginasPdf {
    public static void main(String[] args) throws Exception {
        try (PDDocument doc = PDDocument.load(new File("/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf"))) {
            System.out.println("Numero de paginas: " + doc.getNumberOfPages());
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                float w = (float) doc.getPage(i).getMediaBox().getWidth();
                float h = (float) doc.getPage(i).getMediaBox().getHeight();
                System.out.printf("Pagina %d: ancho=%.2f alto=%.2f%n", i+1, w, h);
            }
        }
    }
}
