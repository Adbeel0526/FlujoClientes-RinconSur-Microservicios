package cl.duocuc.rinconsur.user.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Base64;
import java.util.Iterator;
import java.util.UUID;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

@Component
public class FotosPerfil {

    private static final int MAX_BYTES = 262_500;
    private static final long MAX_PIXELES = 4_000_000;
    private final Path directorio;

    public FotosPerfil(@Value("${perfil.fotos.directorio}") String directorio) {
        this.directorio = Path.of(directorio).toAbsolutePath().normalize();
    }

    public String guardar(String foto) {
        byte[] bytes = validar(foto);
        String referencia = UUID.randomUUID() + ".jpg";
        Path archivo = directorio.resolve(referencia);
        try {
            Files.createDirectories(directorio);
            try (var salida = Files.newOutputStream(archivo, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                try {
                    salida.write(bytes);
                } catch (IOException error) {
                    eliminar(archivo);
                    throw error;
                }
            }
        } catch (IOException error) {
            throw noDisponible();
        }

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int estado) {
                    if (estado == STATUS_ROLLED_BACK) {
                        eliminar(archivo);
                    }
                }
            });
        }
        return referencia;
    }

    public String leer(String referencia) {
        if (!referencia.matches("[a-f0-9-]{36}\\.jpg")) {
            throw noDisponible();
        }
        try (var entrada = Files.newInputStream(directorio.resolve(referencia), LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = entrada.readNBytes(MAX_BYTES + 1);
            if (bytes.length == 0 || bytes.length > MAX_BYTES) {
                throw noDisponible();
            }
            return Base64.getEncoder().encodeToString(bytes);
        } catch (IOException error) {
            throw noDisponible();
        }
    }

    private byte[] validar(String foto) {
        byte[] bytes;
        try {
            if (foto.length() > 350_000) {
                throw fotoInvalida();
            }
            bytes = Base64.getDecoder().decode(foto);
        } catch (IllegalArgumentException error) {
            throw fotoInvalida();
        }
        if (bytes.length < 5 || bytes.length > MAX_BYTES
                || bytes[bytes.length - 2] != (byte) 0xff || bytes[bytes.length - 1] != (byte) 0xd9) {
            throw fotoInvalida();
        }
        try (var entrada = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> lectores = ImageIO.getImageReaders(entrada);
            if (!lectores.hasNext()) {
                throw fotoInvalida();
            }
            ImageReader lector = lectores.next();
            try {
                lector.setInput(entrada);
                if (!"JPEG".equalsIgnoreCase(lector.getFormatName())
                        || (long) lector.getWidth(0) * lector.getHeight(0) > MAX_PIXELES
                        || lector.read(0) == null) {
                    throw fotoInvalida();
                }
            } finally {
                lector.dispose();
            }
        } catch (IOException error) {
            throw fotoInvalida();
        }
        return bytes;
    }

    private void eliminar(Path archivo) {
        try {
            Files.deleteIfExists(archivo);
        } catch (IOException error) {
            LoggerFactory.getLogger(FotosPerfil.class).warn("No se pudo limpiar una foto de una operación fallida");
        }
    }

    private IllegalArgumentException fotoInvalida() {
        return new IllegalArgumentException("La foto debe ser JPEG válido, de hasta 262500 bytes y 4 megapíxeles");
    }

    private ResponseStatusException noDisponible() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Almacenamiento de fotos no disponible");
    }
}
