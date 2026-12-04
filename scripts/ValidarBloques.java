import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;
import java.util.*;
import java.util.Map.Entry;

/**
 * Validador v5: algoritmo híbrido.
 * 1. Nivel 1: divide filas en bloques por gap vertical Y > 20f (como v3, funciona para tablas separadas).
 * 2. Para bloques pequeños (<=15 filas): procesa directamente como una tabla.
 * 3. Para bloques grandes (>15 filas): aplica extraccion por firma X dominante para separar tablas
 *    intercaladas sin gaps Y claros (ej. P2 del informe: presupuesto por departamento, indicadores,
 *    tabla mensual todo mezclado).
 *
 * La compatibilidad de firma X compara solo las posiciones X de inicio de palabra de las palabras
 * en comun (desde el inicio), sin exigir el mismo numero de palabras. Esto permite que encabezados
 * con texto dividido (ej. "Precio unit." en 2 fragmentos) encajen con filas de datos.
 */
public class ValidarBloques {

    static class Texto { String texto; float x, y, ancho, alto; float finX(){return x+ancho;} float centroX(){return x+ancho/2f;} }
    static class Palabra { String texto; float x, y, ancho, alto; float finX(){return x+ancho;} float centroX(){return x+ancho/2f;} }

    static List<List<Texto>> agruparEnFilas(List<Texto> textos) {
        List<List<Texto>> filas = new ArrayList<>();
        for (Texto t : textos) {
            boolean agregada = false;
            for (List<Texto> fila : filas) {
                if (Math.abs(fila.get(fila.size()-1).y - t.y) < 3f) { fila.add(t); agregada = true; break; }
            }
            if (!agregada) { List<Texto> nueva = new ArrayList<>(); nueva.add(t); filas.add(nueva); }
        }
        for (List<Texto> fila : filas) fila.sort(Comparator.comparingDouble((Texto t) -> t.x));
        return filas;
    }

    static List<Palabra> aglutinarFila(List<Texto> fila) {
        List<Palabra> palabras = new ArrayList<>();
        if (fila.isEmpty()) return palabras;
        StringBuilder sb = new StringBuilder(); float xInicio = fila.get(0).x; float y = fila.get(0).y;
        float altoMax = fila.get(0).alto; Texto ultimo = null;
        for (Texto f : fila) {
            if (ultimo != null) {
                float gap = f.x - ultimo.finX();
                if (gap <= 2f) { sb.append(f.texto); altoMax = Math.max(altoMax, f.alto); }
                else { palabras.add(crear(sb.toString(), xInicio, y, ultimo.finX() - xInicio, altoMax)); sb.setLength(0); sb.append(f.texto); xInicio = f.x; altoMax = f.alto; }
            } else { sb.append(f.texto); }
            ultimo = f;
        }
        if (sb.length() > 0 && ultimo != null) palabras.add(crear(sb.toString(), xInicio, y, ultimo.finX() - xInicio, altoMax));
        return palabras;
    }
    static Palabra crear(String t, float x, float y, float a, float h){ Palabra p=new Palabra(); p.texto=t; p.x=x; p.y=y; p.ancho=a; p.alto=h; return p; }

    /** Dos filas son compatibles (misma tabla) si las posiciones X de inicio de sus palabras,
     *  comparadas desde el principio hasta la mas corta, estan todas cercanas. No exige
     *  mismo numero de palabras, así que encabezados con texto dividido encajan con datos. */
    static boolean compatibles(List<Palabra> a, List<Palabra> b, float umbralX) {
        int n = Math.min(a.size(), b.size());
        if (n < 2) return false;
        for (int i = 0; i < n; i++) {
            if (Math.abs(a.get(i).x - b.get(i).x) > umbralX) return false;
        }
        return true;
    }

    /** Clustering de posiciones X comparando con promedio del cluster. */
    static List<Float> clusterizarX(List<Float> xs, float umbral) {
        if (xs.isEmpty()) return new ArrayList<>();
        Collections.sort(xs);
        List<Float> clusters = new ArrayList<>();
        List<Float> actual = new ArrayList<>(); actual.add(xs.get(0));
        for (int i = 1; i < xs.size(); i++) {
            float x = xs.get(i);
            float prom = 0; for (float v : actual) prom += v; prom /= actual.size();
            if (x - prom <= umbral) actual.add(x);
            else { clusters.add(promedio(actual)); actual = new ArrayList<>(); actual.add(x); }
        }
        clusters.add(promedio(actual));
        return clusters;
    }

    static float promedio(List<Float> l) { float s=0; for (float v:l) s+=v; return s/l.size(); }

    /** Detecta columnas por moda: posiciones X de inicio de palabra que aparecen en >= minFilas filas distintas. */
    static List<Float> detectarColumnasPorModa(List<List<Palabra>> filasPalabras, int minFilas) {
        List<Entry<Float,Integer>> entradas = new ArrayList<>();
        for (int fi = 0; fi < filasPalabras.size(); fi++) {
            for (Palabra p : filasPalabras.get(fi)) {
                entradas.add(new AbstractMap.SimpleEntry<>(p.x, fi));
            }
        }
        entradas.sort(Entry.comparingByKey());
        List<Float> todosX = new ArrayList<>();
        for (Entry<Float,Integer> e : entradas) todosX.add(e.getKey());
        List<Float> clusters = clusterizarX(todosX, 15f);

        List<Float> columnas = new ArrayList<>();
        for (float c : clusters) {
            Set<Integer> filasConCluster = new HashSet<>();
            for (Entry<Float,Integer> e : entradas) {
                if (Math.abs(e.getKey() - c) <= 10f) filasConCluster.add(e.getValue());
            }
            if (filasConCluster.size() >= minFilas) columnas.add(c);
        }
        return columnas;
    }

    static int coincidenciasConColumnas(List<Palabra> fila, List<Float> columnas) {
        int c = 0;
        for (Palabra p : fila) {
            for (float col : columnas) {
                if (Math.abs(p.centroX() - col) <= 10f) { c++; break; }
            }
        }
        return c;
    }

    /** Identifica el encabezado: la fila con menos coincidencias con columnas detectadas. */
    static int encontrarEncabezado(List<List<Palabra>> filasPalabras, List<Float> columnas) {
        int mejorIdx = 0; int minCoinc = Integer.MAX_VALUE;
        for (int fi = 0; fi < filasPalabras.size(); fi++) {
            int coinc = coincidenciasConColumnas(filasPalabras.get(fi), columnas);
            if (coinc < minCoinc) { minCoinc = coinc; mejorIdx = fi; }
        }
        return mejorIdx;
    }

    /** Asigna palabras de una fila a columnas por proximidad X (centroX mas cercano). */
    static List<String> asignarPorProximidad(List<Palabra> fila, List<Float> columnas) {
        int numCol = columnas.size();
        List<String> row = new ArrayList<>(Collections.nCopies(numCol, ""));
        boolean[] usada = new boolean[numCol];
        List<Palabra> ordenadas = new ArrayList<>(fila);
        ordenadas.sort(Comparator.comparingDouble((Palabra p) -> p.x));
        for (Palabra p : ordenadas) {
            int mejorCol = -1; float mejorDist = Float.MAX_VALUE;
            for (int c = 0; c < numCol; c++) {
                if (usada[c]) continue;
                float dist = Math.abs(p.centroX() - columnas.get(c));
                if (p.x <= columnas.get(c) + 15f && dist < mejorDist) { mejorDist = dist; mejorCol = c; }
            }
            if (mejorCol >= 0) {
                usada[mejorCol] = true;
                String val = row.get(mejorCol);
                row.set(mejorCol, val.isEmpty() ? p.texto : val + " " + p.texto);
            } else {
                for (int c = numCol - 1; c >= 0; c--) {
                    if (!usada[c]) { usada[c] = true; String val = row.get(c); row.set(c, val.isEmpty() ? p.texto : val + " " + p.texto); break; }
                }
            }
        }
        return row;
    }

    /** Asigna palabras de una fila por rank (i-esima palabra -> i-esima columna). */
    static List<String> asignarPorRank(List<Palabra> fila, int numCol) {
        List<String> row = new ArrayList<>(Collections.nCopies(numCol, ""));
        for (int i = 0; i < fila.size(); i++) {
            if (i < numCol) {
                String val = row.get(i);
                row.set(i, val.isEmpty() ? fila.get(i).texto : val + " " + fila.get(i).texto);
            } else {
                String ultima = row.get(numCol - 1);
                row.set(numCol - 1, (ultima.isEmpty() ? fila.get(i).texto : ultima + " " + fila.get(i).texto));
            }
        }
        return row;
    }

    /**
     * Extrae tablas de una pagina agrupando filas por firma X dominante de forma iterativa.
     * Usado solo para bloques grandes (>15 filas) que contienen tablas intercaladas.
     */
    static List<List<List<Palabra>>> extraerTablasPorFirmaX(
            List<List<Palabra>> filasPalabras,
            List<Float> filasY) {

        int n = filasPalabras.size();
        if (n == 0) return new ArrayList<>();

        boolean[] asignada = new boolean[n];
        List<List<List<Palabra>>> tablas = new ArrayList<>();

        boolean progreso = true;
        while (progreso) {
            progreso = false;
            int mejorIdx = -1; int mejorConteo = 0;

            for (int i = 0; i < n; i++) {
                if (asignada[i]) continue;
                int conteo = 0;
                for (int j = 0; j < n; j++) {
                    if (asignada[j]) continue;
                    if (compatibles(filasPalabras.get(i), filasPalabras.get(j), 10f)) conteo++;
                }
                if (conteo > mejorConteo) { mejorConteo = conteo; mejorIdx = i; }
            }

            if (mejorIdx < 0 || mejorConteo < 3) break;

            progreso = true;

            List<Integer> grupo = new ArrayList<>();
            for (int j = 0; j < n; j++) {
                if (!asignada[j] && compatibles(filasPalabras.get(mejorIdx), filasPalabras.get(j), 10f)) {
                    grupo.add(j);
                    asignada[j] = true;
                }
            }

            grupo.sort((a, b) -> Float.compare(filasY.get(a), filasY.get(b)));

            List<List<Palabra>> tabla = new ArrayList<>();
            for (int idx : grupo) tabla.add(filasPalabras.get(idx));
            tablas.add(tabla);
        }

        tablas.sort((a, b) -> Float.compare(
            a.get(0).get(0).y, b.get(0).get(0).y));
        return tablas;
    }

    /** Procesa un bloque (lista de filas de palabras) y lo escribe como una hoja en el workbook.
     *  Devuelve true si se generó al menos una hoja valida. */
    static boolean procesarBloqueComoTabla(
            List<List<Palabra>> bloque,
            XSSFWorkbook wb,
            int pagina,
            int[] hojaIdxRef,
            String nombreBase) {

        if (bloque.size() < 3) return false;
        int minFilas = Math.max(2, bloque.size() / 3);
        List<Float> columnas = detectarColumnasPorModa(bloque, minFilas);
        if (columnas.size() < 2) return false;
        int puntaje = bloque.size() * columnas.size();
        System.out.println("    Tabla: filas=" + bloque.size() + " columnas=" + columnas.size()
                + " puntaje=" + puntaje + " posiciones=" + columnas);

        int encIdx = encontrarEncabezado(bloque, columnas);

        List<List<Palabra>> ordenadas = new ArrayList<>();
        ordenadas.add(bloque.get(encIdx));
        for (int fi = 0; fi < bloque.size(); fi++) if (fi != encIdx) ordenadas.add(bloque.get(fi));

        int numCol = columnas.size();
        List<List<String>> grid = new ArrayList<>();
        for (int fi = 0; fi < ordenadas.size(); fi++) {
            List<String> row;
            if (fi == 0) row = asignarPorRank(ordenadas.get(fi), numCol);
            else row = asignarPorProximidad(ordenadas.get(fi), columnas);
            grid.add(row);
        }

        int hojaIdx = hojaIdxRef[0] + 1;
        hojaIdxRef[0] = hojaIdx;
        String nombreHoja = "P" + pagina + "_B" + hojaIdx;
        XSSFSheet sheet = wb.createSheet(nombreHoja);
        Font fontBase = wb.createFont(); fontBase.setFontName("Trebuchet MS"); fontBase.setFontHeight((short)200);
        Font fontEnc = wb.createFont(); fontEnc.setFontName("Trebuchet MS"); fontEnc.setFontHeight((short)220); fontEnc.setBold(true);
        CellStyle encStyle = wb.createCellStyle();
        encStyle.setFont(fontEnc); encStyle.setFillForegroundColor(new XSSFColor(new byte[]{(byte)0xFF,(byte)0x4C,(byte)0xAF}));
        encStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        encStyle.setBorderBottom(BorderStyle.THIN); encStyle.setBorderTop(BorderStyle.THIN);
        encStyle.setBorderLeft(BorderStyle.THIN); encStyle.setBorderRight(BorderStyle.THIN);
        encStyle.setAlignment(HorizontalAlignment.CENTER); encStyle.setVerticalAlignment(VerticalAlignment.CENTER);

        for (int fi = 0; fi < grid.size(); fi++) {
            List<String> row = grid.get(fi);
            Row poiRow = sheet.createRow(fi);
            for (int ci = 0; ci < numCol; ci++) {
                Cell cell = poiRow.createCell(ci); cell.setCellValue(row.get(ci));
                CellStyle style = wb.createCellStyle();
                style.setFont(fi == 0 ? fontEnc : fontBase);
                style.setBorderBottom(BorderStyle.THIN); style.setBorderTop(BorderStyle.THIN);
                style.setBorderLeft(BorderStyle.THIN); style.setBorderRight(BorderStyle.THIN);
                style.setVerticalAlignment(VerticalAlignment.CENTER);
                style.setAlignment(HorizontalAlignment.CENTER);
                if (fi == 0) cell.setCellStyle(encStyle); else cell.setCellStyle(style);
            }
        }
        for (int j = 0; j < numCol; j++) {
            int maxLen = 0;
            for (List<String> row : grid) if (j < row.size()) maxLen = Math.max(maxLen, row.get(j).length());
            int ancho = Math.max(Math.min((int)(maxLen * 256 * 1.2f), 256 * 50), 256 * 10);
            sheet.setColumnWidth(j, ancho);
        }
        for (int i = 0; i < grid.size(); i++) {
            Row r = sheet.getRow(i);
            if (r != null) r.setHeightInPoints(i == 0 ? 20f : 16f);
        }
        System.out.println("      Hoja " + nombreHoja + ": " + grid.size() + " filas x " + numCol + " columnas");
        return true;
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("Uso: java ValidarBloques <archivo.pdf> [archivo2.pdf ...]");
            return;
        }
        for (String pdfPath : args) {
            System.out.println("=== " + pdfPath + " ===");
            try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
                int pagina = 0;
                for (PDPage p : doc.getDocumentCatalog().getPages()) {
                    pagina++;
                    List<Texto> textos = new ArrayList<>();
                    PDFTextStripper stripper = new PDFTextStripper() {
                        @Override protected void processTextPosition(TextPosition pos) {
                            String t = pos.getUnicode();
                            if (t != null && !t.trim().isEmpty()) {
                                Texto tx = new Texto(); tx.texto = t; tx.x = pos.getX();
                                tx.y = p.getMediaBox().getHeight() - pos.getY();
                                tx.ancho = pos.getWidth(); tx.alto = pos.getHeight(); textos.add(tx);
                            }
                        }
                    };
                    stripper.setStartPage(pagina); stripper.setEndPage(pagina);
                    stripper.getText(doc);
                    textos.sort(Comparator.comparingDouble((Texto t) -> t.y).thenComparingDouble(t -> t.x));

                    List<List<Texto>> filasTexto = agruparEnFilas(textos);
                    if (filasTexto.isEmpty()) continue;
                    List<List<Palabra>> filasPalabras = new ArrayList<>();
                    for (List<Texto> fila : filasTexto) filasPalabras.add(aglutinarFila(fila));

                    List<Float> filasY = new ArrayList<>();
                    for (List<Texto> fila : filasTexto) filasY.add(fila.get(0).y);

                    // Nivel 1: dividir por gap Y principal (20f)
                    List<List<List<Palabra>>> bloquesN1 = new ArrayList<>();
                    List<List<Palabra>> actual = new ArrayList<>();
                    for (int i = 0; i < filasPalabras.size(); i++) {
                        if (i > 0 && filasY.get(i) - filasY.get(i-1) > 20f) { if (!actual.isEmpty()) bloquesN1.add(actual); actual = new ArrayList<>(); }
                        actual.add(filasPalabras.get(i));
                    }
                    if (!actual.isEmpty()) bloquesN1.add(actual);

                    System.out.println("  Pagina " + pagina + ": " + bloquesN1.size() + " bloques nivel 1");

                    String nombreBase = new File(pdfPath).getName().replace(".pdf","");
                    int[] hojaIdx = {0};
                    try (XSSFWorkbook wb = new XSSFWorkbook()) {
                        for (List<List<Palabra>> bloque : bloquesN1) {
                            if (bloque.size() < 3) continue;

                            // Heuristica: si todas las filas empiezan con la misma X (dentro de 15f),
                            // es una tabla simple (encabezado + datos con mismas columnas). Procesar directamente
                            // con el metodo v3 (detectarColumnasPorModa + encontrarEncabezado), que maneja bien
                            // encabezados con texto dividido. Solo usar firma X dominante cuando hay varianza
                            // en la X de inicio, senal de tablas intercaladas sin gaps Y claros.
                            boolean mismaFirmaInicio = true;
                            float xPrimera = bloque.get(0).get(0).x;
                            for (List<Palabra> fila : bloque) {
                                if (fila.isEmpty()) continue;
                                if (Math.abs(fila.get(0).x - xPrimera) > 15f) { mismaFirmaInicio = false; break; }
                            }

                            if (mismaFirmaInicio || bloque.size() <= 15) {
                                procesarBloqueComoTabla(bloque, wb, pagina, hojaIdx, nombreBase);
                            } else {
                                // Bloque grande con tablas intercaladas: separar por firma X dominante
                                List<List<List<Palabra>>> tablas = extraerTablasPorFirmaX(bloque, filasY);
                                for (List<List<Palabra>> tabla : tablas) {
                                    procesarBloqueComoTabla(tabla, wb, pagina, hojaIdx, nombreBase);
                                }
                            }
                        }
                        if (hojaIdx[0] > 0) {
                            String outPath = "/tmp/validacion_" + nombreBase + "_p" + pagina + ".xlsx";
                            try (FileOutputStream fos = new FileOutputStream(outPath)) { wb.write(fos); }
                            System.out.println("  Escrito: " + outPath + " (" + hojaIdx[0] + " hojas)");
                        } else {
                            System.out.println("  Ningun bloque valido en la pagina " + pagina);
                        }
                    }
                }
            }
        }
    }
}
