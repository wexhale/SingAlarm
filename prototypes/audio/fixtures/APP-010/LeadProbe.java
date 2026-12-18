import java.io.BufferedReader;
import java.io.FileReader;
import java.util.Locale;

/** Deterministic mono mix after 8 kHz decoding, with a one-second accompaniment loop. */
public class LeadProbe {
    static final int RATE = 8000, FRAME = 320;
    static double tone(double hz, double t) {
        double phase = 2 * Math.PI * hz * t;
        return Math.sin(phase) + .22 * Math.sin(2 * phase);
    }

    // SongAnalyzer mono input: mid/side weighting and band filter; frame autocorrelation.
    static class Analyzer {
        double power, low, high;
        double[] frame = new double[FRAME], scores = new double[122];
        void add(int i, double x) {
            power = .985 * power + .015 * x * x;
            low += .054 * (x - low);
            high += .70 * (x - high);
            frame[i] = (high - low) * power / (power + 1e-12);
        }
        double pitch() {
            double mean = 0, energy = 0, best = 0;
            for (double x : frame) mean += x / FRAME;
            for (int i = 0; i < FRAME; i++) {
                frame[i] -= mean;
                energy += frame[i] * frame[i];
            }
            if (energy < FRAME * 1e-7) return 0;
            for (int lag = 7; lag < scores.length; lag++) {
                double dot = 0;
                for (int i = lag; i < FRAME; i++) dot += frame[i] * frame[i-lag];
                scores[lag] = dot / energy;
                best = Math.max(best, scores[lag]);
            }
            for (int k = 8; k < scores.length-1; k++)
                if (scores[k] >= Math.max(.5, .93*best) && scores[k] >= scores[k+1]
                        && scores[k] > scores[k-1]) return (double) RATE/k;
            return 0;
        }
    }

    public static void main(String[] args) throws Exception {
        double[] intro = new double[RATE];
        for (int i=0; i<RATE; i++) intro[i] = tone(261.63, (double)i/RATE);
        for (int db : new int[]{0,6,12}) for (int shift : new int[]{0,8}) {
            double gain = .11 * Math.pow(10, db/20.);
            Analyzer[] paths = {new Analyzer(), new Analyzer(), new Analyzer()};
            int[] lead = new int[3], piano = new int[3];
            long start = System.nanoTime();
            for (int n=0; n<4*RATE; n++) {
                double voice = .11*tone(329.63,(double)n/RATE);
                double mix = voice + gain*intro[(n+shift)%RATE];
                int i = n%FRAME;
                paths[0].add(i,mix);
                paths[1].add(i,mix-gain*intro[n%RATE]);
                paths[2].add(i,voice);
                if (i == FRAME-1) for (int p=0; p<3; p++) {
                    double hz = paths[p].pitch();
                    if (Math.abs(1200*Math.log(hz/329.63)/Math.log(2)) <= 50) lead[p]++;
                    if (Math.abs(1200*Math.log(hz/261.63)/Math.log(2)) <= 50) piano[p]++;
                }
            }
            System.out.printf(Locale.ROOT,"dB=%d shift=%d E=%s C=%s ms=%.1f%n",db,shift,
                    java.util.Arrays.toString(lead),java.util.Arrays.toString(piano),
                    (System.nanoTime()-start)/1e6);
        }
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/status"))) {
            String line;
            while ((line=reader.readLine()) != null) if (line.startsWith("VmHWM:")) System.out.println(line);
        }
    }
}
