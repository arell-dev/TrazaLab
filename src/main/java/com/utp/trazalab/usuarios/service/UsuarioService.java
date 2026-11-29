package com.utp.trazalab.usuarios.service;

import com.utp.trazalab.usuarios.model.Usuario;
import com.utp.trazalab.usuarios.repository.UsuarioRepository;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UsuarioService {
    private final UsuarioRepository usuarios;

    public UsuarioService(UsuarioRepository usuarios) {
        this.usuarios = usuarios;
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> buscarPorId(Integer usuarioId) {
        return usuarios.findById(usuarioId);
    }

    @Transactional(readOnly = true)
    public Optional<Usuario> buscarPorCorreo(String correo) {
        return usuarios.findByCorreoIgnoreCase(correo);
    }

}
