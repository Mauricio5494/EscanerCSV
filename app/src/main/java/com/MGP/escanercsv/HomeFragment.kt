package com.MGP.escanercsv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.fragment.app.Fragment

class HomeFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        val view = inflater.inflate(R.layout.fragment_home, container, false)

        val btnCamara = view.findViewById<Button>(R.id.btnEscanearCamara)
        btnCamara.setOnClickListener {
            val activity = requireActivity() as MainActivity
            activity.cargarFragmento(CameraFragment())
        }

        val btnGaleria = view.findViewById<Button>(R.id.btnEscanearGaleria)
        btnGaleria.setOnClickListener {
            val activity = requireActivity() as MainActivity
            activity.cargarFragmento(GalleryFragment())
        }

        val btnDonar = view.findViewById<Button>(R.id.btnDonarPayPal)
        btnDonar.setOnClickListener {
            val url = requireContext().getString(R.string.url_paypal)
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(intent)
        }

        return view
    }
}
