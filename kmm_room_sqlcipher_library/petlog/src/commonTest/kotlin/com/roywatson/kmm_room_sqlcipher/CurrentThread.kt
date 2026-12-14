package com.roywatson.kmm_room_sqlcipher

/** Something that identifies the calling thread, compared with `==`. */
internal expect fun currentThreadKey(): Any
