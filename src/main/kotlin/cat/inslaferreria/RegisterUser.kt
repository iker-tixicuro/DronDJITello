package cat.inslaferreria

import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    print("Nom d'usuari: ")
    val username: String = readln()

    print("Contrasenya: ")
    val password: String = readln()

    val registered: Boolean = AuthManager.registerUser(username, password)

    if (registered) {
        println("Usuari registrat correctament")
    } else {
        println("L'usuari ja existeix")
    }
}