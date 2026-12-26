package br.valkeyluz;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** As músicas já convertidas, guardadas só dentro do app: servem para trocar de música sem sair do jogo. */
final class Historico {
    private static final int MAXIMO = 50;           // passou disso, a mais antiga sai; as favoritas e as do test drive não contam e nunca saem

    static final class Musica { String id, titulo; int notas; long dura, quando, chave; boolean favorita, fixa; }

    private static File pasta(Context c) { File p = new File(c.getFilesDir(), "historico"); p.mkdirs(); return p; }
    private static File arquivo(Context c, String id) { return new File(pasta(c), id + ".txt"); }
    private static File marca(Context c, String id) { return new File(pasta(c), id + ".fav"); }

    static synchronized void favoritar(Context c, String id, boolean sim) {
        try {
            if (!sim) Files.deleteIfExists(marca(c, id).toPath());
            else if (arquivo(c, id).exists()) marca(c, id).createNewFile();
        } catch (IOException e) { br.valkeyluz.Musica.anotar(c, "favorita: " + e); }
    }

    /** Sai só do app. As do test drive ficam sempre. Devolve se apagou. */
    static synchronized boolean apagar(Context c, String id) {
        for (Musica m : lista(c)) if (m.id.equals(id)) {
            if (m.fixa || !arquivo(c, id).delete()) return false;
            marca(c, id).delete();
            return true;
        }
        return false;
    }

    private static List<Long> deFabrica = new ArrayList<>();
    private static List<Long> chavesDeTeste(Context c) {
        if (deFabrica.isEmpty()) { List<Long> l = new ArrayList<>(); for (String[] s : testes(c)) l.add(chave(s[1])); deFabrica = l; }
        return deFabrica;
    }

    /** Quem já usava o app antes do histórico começa com a música que já estava nele, mesmo que uma nova chegue primeiro. */
    static synchronized void comecar(Context c) {
        SharedPreferences p = c.getSharedPreferences("valkey", 0);
        if (!p.getBoolean("testes", false) && lista(c).isEmpty()) {        // só na primeira vez: a que a pessoa apagar não volta
            String[] a = br.valkeyluz.Musica.arquivada(c);
            if (a != null) gravar(c, "00000000", a[0], a[1], 0);
        }
        List<Long> faltam = new ArrayList<>(chavesDeTeste(c)), ordem = chavesDeTeste(c);
        for (Musica m : lista(c)) faltam.remove(m.chave);
        if (!faltam.isEmpty()) {
            List<String[]> l = testes(c);
            for (int i = 0; i < l.size(); i++) if (faltam.contains(ordem.get(i)))
                gravar(c, "7e57000" + (i + 1), l.get(i)[0], l.get(i)[1], i < 3 ? (3 - i) * 1000L : 1000L / (i - 1));
        }
        p.edit().putBoolean("testes", true).apply();
    }

    /** As músicas que já vêm no app, uma por linha: título | notas. Ficam sempre na lista, no fim. */
    static List<String[]> testes(Context c) {
        List<String[]> l = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("testes.txt"), StandardCharsets.UTF_8))) {
            for (String s; (s = r.readLine()) != null; ) { int i = s.indexOf('|'); if (i > 0) l.add(new String[]{s.substring(0, i), s.substring(i + 1)}); }
        } catch (IOException e) { br.valkeyluz.Musica.anotar(c, "testes: " + e); }
        return l;
    }
    static boolean deTeste(Musica m) { return m.quando < 1_000_000; }

    /**
     * `id` identifica o arquivo de onde a música veio: mudar o nome ou o BPM troca a mesma linha em vez de criar outra.
     * A mesma música por outro caminho (o .mid mandado pelo Melodix Mobile) também não repete. Devolve se guardou.
     */
    static synchronized boolean guardar(Context c, String id, String titulo, String dados) {
        comecar(c);
        return gravar(c, id, titulo, dados, 0);
    }
    /** `quando` 0 é agora. A música de teste entra com data antiga: não toma o lugar de nenhuma da pessoa. */
    private static boolean gravar(Context c, String id, String titulo, String dados, long quando) {
        if (id == null || !id.matches("[0-9a-f]{4,32}") || titulo == null || dados == null) return false;
        File novo = new File(pasta(c), "novo");
        try {
            int[][] d = Plano.ler(dados).clone();
            if (d.length == 0) return false;
            long fim = 0, chave = chave(d);
            for (int[] n : d) fim = Math.max(fim, n[2]);
            titulo = titulo.replaceAll("\\s+", " ").trim();
            if (titulo.length() > 120) titulo = titulo.substring(0, 120);
            String s = (titulo.isEmpty() ? "Música" : titulo) + "\n" + d.length + " " + fim + " " + chave + "\n" + dados;
            try (FileOutputStream o = new FileOutputStream(novo)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }      // grava ao lado e troca: nunca fica pela metade
            for (Musica m : lista(c)) if (!m.id.equals(id) && chaveDe(c, m.id) == chave) {
                if (quando > 0) { novo.delete(); return true; }          // a pessoa já tem esta: fica a dela
                if (m.favorita) { marca(c, id).createNewFile(); marca(c, m.id).delete(); }        // a mesma música continua favorita
                arquivo(c, m.id).delete();
            }
            if (quando > 0) novo.setLastModified(quando);
            Files.move(novo.toPath(), arquivo(c, id).toPath(), StandardCopyOption.REPLACE_EXISTING);
            int comuns = 0;
            for (Musica m : lista(c)) if (!m.favorita && !m.fixa && ++comuns > MAXIMO) arquivo(c, m.id).delete();
            return true;
        } catch (IOException | RuntimeException e) {
            novo.delete();
            br.valkeyluz.Musica.anotar(c, "historico: " + e);
            return false;
        }
    }

    /** Igual para as mesmas notas, seja qual for o nome da música. Põe `d` em ordem. */
    private static long chave(int[][] d) {
        Arrays.sort(d, (a, b) -> a[1] != b[1] ? Integer.compare(a[1], b[1]) : Integer.compare(a[0], b[0]));
        long chave = d.length;
        for (int[] n : d) chave = (chave * 31 + n[0]) * 31 + n[1];
        return chave;
    }
    /** 0: nenhuma música. */
    static long chave(String dados) {
        try { return dados == null ? 0 : chave(Plano.ler(dados).clone()); } catch (RuntimeException estragada) { return 0; }
    }

    private static String[] cabeca(File f) throws IOException {
        try (BufferedReader r = Files.newBufferedReader(f.toPath())) { return new String[]{r.readLine(), r.readLine()}; }
    }
    private static long chaveDe(Context c, String id) {
        try { return Long.parseLong(cabeca(arquivo(c, id))[1].split(" ")[2]); } catch (IOException | RuntimeException estragada) { return 0; }
    }

    /** As favoritas em cima; em cada parte, da mais nova para a mais antiga. */
    static synchronized List<Musica> lista(Context c) {
        List<Musica> l = new ArrayList<>();
        File[] fs = pasta(c).listFiles((p, n) -> n.endsWith(".txt"));
        if (fs != null) for (File f : fs) try {
            String[] s = cabeca(f), n = s[1].split(" ");
            Musica m = new Musica();
            m.id = f.getName().replace(".txt", "");
            m.titulo = s[0];
            m.notas = Integer.parseInt(n[0]);
            m.dura = Long.parseLong(n[1]);
            m.chave = Long.parseLong(n[2]);
            m.quando = f.lastModified();
            m.fixa = chavesDeTeste(c).contains(m.chave);
            m.favorita = marca(c, m.id).exists();
            l.add(m);
        } catch (IOException | RuntimeException estragada) { f.delete(); }
        l.sort((a, b) -> a.favorita != b.favorita ? (a.favorita ? -1 : 1) : Long.compare(b.quando, a.quando));
        return l;
    }

    static synchronized String dados(Context c, String id) {
        try {
            String s = new String(Files.readAllBytes(arquivo(c, id).toPath()), StandardCharsets.UTF_8);
            return s.substring(s.indexOf('\n', s.indexOf('\n') + 1) + 1);
        } catch (IOException | RuntimeException naoTem) { return null; }
    }
}