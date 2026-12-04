import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import java.io.*;

public class TestTextoPlano {
    public static void main(String[] args) throws Exception {
        String pdfPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf";
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            PDFTextStripper stripper = new PDFTextStripper();
            String texto = stripper.getText(doc);
            System.out.println("Longitud total: " + texto.length());
            System.out.println("Numero de lineas: " + texto.lines().count());
            System.out.println("\n=== PRIMERAS 30 LINEAS ===");
            int i = 0;
            for (String linea : texto.lines().limit(30).toList()) {
                System.out.printf("L%02d: %s%n", ++i, linea);
            }
        }
    }
}
