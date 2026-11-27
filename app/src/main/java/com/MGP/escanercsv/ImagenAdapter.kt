package com.MGP.escanercsv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import java.io.InputStream

class ImagenAdapter(
    private val contexto: Context,
    private val imagenes: List<ImagenItem>,
    private val listener: (ImagenItem) -> Unit
) : RecyclerView.Adapter<ImagenAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val imgMiniatura: ImageView = view.findViewById(R.id.imgMiniatura)
        val txtNombre: TextView = view.findViewById(R.id.txtNombreImagen)
        val txtTamaño: TextView = view.findViewById(R.id.txtTamañoImagen)
    }

    override fun onCreateViewHolder(parent: ViewGroup, tipo: Int): ViewHolder {
        val vista = LayoutInflater.from(contexto)
            .inflate(R.layout.item_imagen, parent, false)
        return ViewHolder(vista)
    }

    override fun onBindViewHolder(holder: ViewHolder, posicion: Int) {
        val item = imagenes[posicion]
        holder.txtNombre.text = item.nombre
        holder.txtTamaño.text = item.tamaño

        // Cargar miniatura
        try {
            val stream: InputStream? = contexto.contentResolver.openInputStream(item.uri)
            val opciones = BitmapFactory.Options()
            opciones.inSampleSize = 4 // Reducir tamaño para miniatura
            val bitmap = BitmapFactory.decodeStream(stream, null, opciones)
            stream?.close()
            if (bitmap != null) {
                holder.imgMiniatura.setImageBitmap(bitmap)
            } else {
                holder.imgMiniatura.setImageResource(android.R.drawable.ic_menu_gallery)
            }
        } catch (e: Exception) {
            holder.imgMiniatura.setImageResource(android.R.drawable.ic_menu_gallery)
        }

        holder.itemView.setOnClickListener {
            listener(item)
        }
    }

    override fun getItemCount(): Int = imagenes.size
}
