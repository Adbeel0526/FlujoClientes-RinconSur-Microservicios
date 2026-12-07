package cl.duocuc.rinconsur.user;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import cl.duocuc.rinconsur.user.data.entity.UsuarioEntity;
import cl.duocuc.rinconsur.user.data.repository.*;
import cl.duocuc.rinconsur.user.dto.*;
import cl.duocuc.rinconsur.user.exception.CorreoRegistradoException;
import cl.duocuc.rinconsur.user.exception.UsuarioNoEncontradoException;
import cl.duocuc.rinconsur.user.model.Rol;
import cl.duocuc.rinconsur.user.service.UsuarioService;
import cl.duocuc.rinconsur.user.service.FotosPerfil;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

class UsuarioServiceTest {
    private final UsuarioRepository datos = mock(UsuarioRepository.class);
    private final AuditoriaUsuarioRepository auditoria = mock(AuditoriaUsuarioRepository.class);
    @org.junit.jupiter.api.io.TempDir
    java.nio.file.Path directorio;
    private UsuarioService servicio;
    private final UsuarioEntity usuario = new UsuarioEntity(1L, "Ana", "ana@example.test", Rol.OBSERVADOR,
        true, "", "", null, 0L);

    @BeforeEach
    void preparar() {
        servicio = new UsuarioService(datos, auditoria, new FotosPerfil(directorio.toString()));
        when(datos.findById(1L)).thenReturn(Optional.of(usuario));
        when(datos.saveAndFlush(any(UsuarioEntity.class))).thenAnswer(invocacion -> {
            UsuarioEntity guardado = invocacion.getArgument(0);
            if (guardado.getId() == null) guardado.setId(2L);
            return guardado;
        });
    }

    @Test
    void creaConCorreoNormalizadoYRegistraAuditoria() {
        var cuenta = servicio.crearUsuario(new UsuarioRequest(" Pedro ", " Pedro@Example.Test ", Rol.SUPERVISOR, null, "Pérez", false, null), 1L);
        assertEquals("pedro@example.test", cuenta.correo());
        assertEquals("Pedro", cuenta.nombre());
        assertTrue(cuenta.activo());
        verify(auditoria).save(argThat(e -> e.getAccion().equals("USUARIO_CREADO")));
    }

    @Test
    void bloqueaCorreosDuplicados() {
        when(datos.findByCorreo("ana@example.test")).thenReturn(usuario);
        assertThrows(CorreoRegistradoException.class,
            () -> servicio.crearUsuario(new UsuarioRequest("Ana", "ANA@example.test", Rol.OBSERVADOR, true, "Pérez", false, null), null));

        var alta = new UsuarioRequest("Ana", "ana@example.test", Rol.OBSERVADOR, false, "", true, null);
        assertThrows(CorreoRegistradoException.class, () -> servicio.crearUsuario(alta, 9L));
        usuario.setActivo(false);
        usuario.setAltaPendiente(true);
        assertEquals(1L, servicio.crearUsuario(alta, 9L).id());
        assertThrows(CorreoRegistradoException.class, () -> servicio.cambiarEstado(1L, true, null));
        verify(datos, never()).saveAndFlush(any());
    }

    @Test
    void permiteEditarYDesactivar() {
        assertEquals(Rol.SUPERVISOR, servicio.actualizarUsuario(1,
            new UsuarioRequest("Ana", "ana@example.test", Rol.SUPERVISOR, null, "Pérez", false, null), 1L).rol());
        assertFalse(servicio.cambiarEstado(1, false, 1L).activo());
        assertFalse(servicio.cambiarEstado(1, false, 1L).activo());
        assertEquals("Ana", servicio.obtenerUsuario(1).nombre());
    }

    @Test
    void validaElFormatoDeLaFoto() throws java.io.IOException {
        assertThrows(IllegalArgumentException.class, () -> servicio.actualizarPerfil(1,
            new PerfilRequest("Ana", "", "ana@example.test", "", "no-es-jpeg")));
        var salida = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB),
                "jpeg", salida);
        String foto = java.util.Base64.getEncoder().encodeToString(salida.toByteArray());
        usuario.setFoto("foto-anterior");
        assertEquals("foto-anterior", servicio.perfil(1).foto());
        assertEquals("Pérez", servicio.actualizarPerfil(1,
            new PerfilRequest("Ana", "Pérez", "ana@example.test", "+56912345678", foto)).apellido());
        assertEquals(foto, servicio.perfil(1).foto());
        assertEquals("912345678", servicio.perfil(1).telefono());
        assertEquals("foto-anterior", usuario.getFoto());
        assertTrue(java.nio.file.Files.isRegularFile(directorio.resolve(usuario.getFotoArchivo())));
        assertNull(servicio.actualizarPerfil(1, new PerfilRequest("Ana", "Pérez", "ana@example.test", "", null)).foto());
        assertEquals("foto-anterior", usuario.getFoto());
    }

    @Test
    void eliminaLogicamenteYConservaElUltimoAdministrador() {
        var admin = new UsuarioEntity(2L, "Admin", "admin@example.test", Rol.ADMINISTRADOR,
                true, "", "", null, 0L);
        when(datos.findById(2L)).thenReturn(Optional.of(admin));
        when(datos.bloquearAdministradoresActivos()).thenReturn(List.of(admin));

        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> servicio.eliminarUsuario(2, 2));
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> servicio.cambiarEstado(2, false, null));
        servicio.eliminarUsuario(1, 2);
        assertTrue(usuario.isEliminado());
        assertFalse(usuario.getActivo());
        assertEquals("ana@example.test", usuario.getCorreo());
        assertThrows(UsuarioNoEncontradoException.class, () -> servicio.obtenerUsuario(1));
        when(datos.findByCorreo("ana@example.test")).thenReturn(usuario);
        assertThrows(UsuarioNoEncontradoException.class, () -> servicio.obtenerUsuarioPorCorreo("ana@example.test"));
        verify(auditoria).save(argThat(e -> e.getAccion().equals("USUARIO_ELIMINADO")));
    }

    @Test
    void paginaYBuscaUsuarios() {
        when(datos.findByCorreo("ana@example.test")).thenReturn(usuario);
        when(datos.directorio(eq("ana"), eq(Rol.OBSERVADOR), eq(true), any(PageRequest.class))).thenReturn(new PageImpl<>(List.of(usuario)));
        assertEquals(1, servicio.obtenerUsuarios(0, 10, " Ana ", Rol.OBSERVADOR, true).totalUsuarios());
        assertEquals(1, servicio.obtenerUsuarioPorCorreo("ANA@example.test").id());
        assertThrows(UsuarioNoEncontradoException.class, () -> servicio.obtenerUsuarioPorCorreo("nadie@example.test"));
    }
}
