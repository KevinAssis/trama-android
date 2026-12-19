package dev.trama.ime;

import android.app.Application;
import java.io.IOException;

public final class TramaApplication extends Application {
    @Override public void onCreate() {
        super.onCreate();
        try {
            Corners.loadDefaults(getAssets().open("layouts/qwerty-us.tsv"));
        } catch (IOException error) {
            throw new IllegalStateException("Falha ao carregar o layout do modo Cantos", error);
        }
    }
}
